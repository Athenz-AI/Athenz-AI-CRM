package ai.athenz.crm.pipeline;

import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
class PipelineService {
    record StageDraft(UUID id,String name,Integer probability,String outcome) {}
    record StageView(UUID id,String name,int probability,String outcome) {}
    record PipelineDraft(String name,List<StageDraft> stages) {}
    record PipelineEdit(String name,List<StageDraft> stages,Long version) {}
    record PipelineView(UUID id,String name,long version,List<StageView> stages) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private final JdbcClient db;
    private final WorkspaceService workspaces;

    PipelineService(JdbcClient db,WorkspaceService workspaces) {
        this.db = db;
        this.workspaces = workspaces;
    }

    private void authorizeWrite(Principal actor,UUID tenant,UUID requestId) {
        if (!workspaces.scopeWorkspace(actor,tenant,true).managesTeam()) throw denied();
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
    }

    public List<PipelineView> list(Principal actor,UUID tenant,UUID after) {
        if (!workspaces.scopeWorkspace(actor,tenant,false).canAccessLeads()) throw denied();
        if (after!=null) {
            db.sql("select 1 from pipelines where tenant_id=? and id=?").param(tenant).param(after)
                .query(Integer.class).optional().orElseThrow(PipelineService::missing);
        }
        return current(tenant,after==null ? "" : " and id>:bound",after);
    }

    private PipelineView pipeline(UUID tenant,UUID id) {
        return current(tenant," and id=:bound",id).stream().findFirst().orElseThrow(PipelineService::missing);
    }

    private List<PipelineView> current(UUID tenant,String condition,UUID bound) {
        // Page the parents before joining stages. Each row comes from the same statement snapshot.
        var query = db.sql("""
            with page as (
              select tenant_id,id,name,version from pipelines where tenant_id=:tenant %s order by id limit 100
            )
            select p.id,p.name,p.version,s.id as stage_id,s.name as stage_name,s.probability,s.outcome
            from page p join pipeline_stages s on s.tenant_id=p.tenant_id and s.pipeline_id=p.id and s.version=p.version
            order by p.id,s.position
            """.formatted(condition)).param("tenant",tenant);
        if (bound!=null) query.param("bound",bound);
        return query.query(rs -> {
            List<PipelineView> result = new ArrayList<>();
            while (rs.next()) {
                UUID id = rs.getObject("id",UUID.class);
                if (result.isEmpty() || !result.getLast().id().equals(id)) {
                    result.add(new PipelineView(id,rs.getString("name"),rs.getLong("version"),new ArrayList<>()));
                }
                result.getLast().stages().add(new StageView(rs.getObject("stage_id",UUID.class),
                    rs.getString("stage_name"),rs.getInt("probability"),rs.getString("outcome")));
            }
            return result;
        });
    }

    public PipelineView create(Principal actor,UUID tenant,PipelineDraft draft,UUID key,UUID requestId) {
        authorizeWrite(actor,tenant,requestId);
        String name = cleanName(draft.name());
        List<StageView> stages = validate(draft.stages(),List.of());
        byte[] fingerprint = fingerprint(name,stages);
        var previous = db.sql("""
            select id,fingerprint from pipelines where tenant_id=:tenant and created_by=actor_id() and request_key=:key
            """).param("tenant",tenant).param("key",key).query(Receipt.class).optional();
        if (previous.isPresent()) {
            if (!MessageDigest.isEqual(previous.get().fingerprint(),fingerprint)) throw conflict();
            return pipeline(tenant,previous.get().id());
        }
        UUID id = db.sql("""
            insert into pipelines(tenant_id,name,created_by,request_key,fingerprint)
            values (:tenant,:name,actor_id(),:key,:fingerprint) returning id
            """).param("tenant",tenant).param("name",name).param("key",key).param("fingerprint",fingerprint)
            .query(UUID.class).single();
        return appendStages(tenant,new PipelineView(id,name,1,stages));
    }

    public PipelineView edit(Principal actor,UUID tenant,UUID id,PipelineEdit edit,UUID requestId) {
        authorizeWrite(actor,tenant,requestId);
        PipelineView previous = pipeline(tenant,id);
        if (edit.version()==null || edit.version()<1) throw invalid();
        if (previous.version()!=edit.version()) throw conflict();
        String name = cleanName(edit.name());
        List<StageView> stages = validate(edit.stages(),previous.stages());
        int changed = db.sql("""
            update pipelines set name=:name,version=version+1 where tenant_id=:tenant and id=:id and version=:version
            """).param("tenant",tenant).param("id",id).param("name",name).param("version",edit.version()).update();
        if (changed!=1) throw conflict();
        return appendStages(tenant,new PipelineView(id,name,previous.version()+1,stages));
    }

    private PipelineView appendStages(UUID tenant,PipelineView pipeline) {
        int position = 1;
        for (StageView stage:pipeline.stages()) {
            db.sql("""
                insert into pipeline_stages(tenant_id,pipeline_id,version,id,position,name,probability,outcome)
                values (?,?,?,?,?,?,?,?)
                """).param(tenant).param(pipeline.id()).param(pipeline.version()).param(stage.id()).param(position++)
                .param(stage.name()).param(stage.probability()).param(stage.outcome()).update();
        }
        return pipeline;
    }

    private static List<StageView> validate(List<StageDraft> stages,List<StageView> existing) {
        if (stages==null || stages.size()<3 || stages.size()>30) throw invalid();
        var previous = new HashMap<UUID,String>();
        for (StageView stage:existing) previous.put(stage.id(),stage.outcome());
        var names = new HashSet<String>();
        var seen = new HashSet<UUID>();
        List<StageView> result = new ArrayList<>();
        for (int i=0;i<stages.size();i++) {
            StageDraft stage = stages.get(i);
            if (stage==null || stage.probability()==null || stage.probability()<0 || stage.probability()>100) throw invalid();
            String name = cleanName(stage.name());
            if (!names.add(name.toLowerCase(Locale.ROOT))) throw invalid();
            UUID id = stage.id();
            if (id!=null) {
                if (existing.isEmpty() || !seen.add(id)) throw invalid();
                String outcome = previous.get(id);
                if (outcome==null) throw missing();
                if (!outcome.equals(stage.outcome())) throw conflict();
            }
            int remaining = stages.size()-i;
            String expected = switch (remaining) {
                case 1 -> "LOST";
                case 2 -> "WON";
                default -> "OPEN";
            };
            if (!expected.equals(stage.outcome()) || (remaining==1 && stage.probability()!=0)
                    || (remaining==2 && stage.probability()!=100)) throw invalid();
            result.add(new StageView(id==null ? UUID.randomUUID() : id,name,stage.probability(),expected));
        }
        if (!seen.containsAll(previous.keySet())) throw conflict();
        return result;
    }

    private static String cleanName(String name) {
        if (name==null || name.isBlank() || name.strip().length()>80 ||
                name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.SURROGATE)) {
            throw invalid();
        }
        return name.strip();
    }

    private static byte[] fingerprint(String name,List<StageView> stages) {
        StringBuilder material = new StringBuilder(name);
        for (StageView stage:stages) {
            material.append('\0').append(stage.name()).append('\0').append(stage.probability()).append('\0').append(stage.outcome());
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(material.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
