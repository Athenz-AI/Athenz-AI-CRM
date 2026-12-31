package ai.athenz.crm.deals;

import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.fields.FieldService.FieldValue;
import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class DealService {
    enum State { ACTIVE, ARCHIVED, ALL }
    enum Ownership { ALL, UNASSIGNED }
    record DealDraft(String title,UUID accountId,UUID contactId,UUID pipelineId,List<FieldValue> customFields,Boolean unassigned, String details, String requirements, String deliveryTeam) {}
    record DealEdit(Long version,String title,List<FieldValue> customFields) {}
    record DealArchive(Long version) {}
    // Preserve the JSON token type for amount. Jackson otherwise coerces numbers into strings.
    record DealMove(Long version,UUID stageId,Object amount,String currency,String closeDate,String lostReason) {}
    public record DealView(UUID id,String title,UUID accountId,UUID contactId,UUID ownerId,UUID pipelineId,
                    UUID stageId,String stageName,String outcome,String amount,String currency,LocalDate closeDate,
                    String lostReason,OffsetDateTime createdAt,OffsetDateTime archivedAt,long version, String details, String requirements, String deliveryTeam) {}
    record DealHistory(long version,UUID fromStageId,String fromStageName,UUID toStageId,String toStageName,
                       String outcome,String amount,String currency,LocalDate closeDate,String lostReason,OffsetDateTime createdAt) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private record Stage(UUID id,long version,String outcome) {}
    private record Closing(BigDecimal amount,String currency,LocalDate date,String reason) {}

    private static final String SELECT = """
        select d.id,d.title,a.id as account_id,c.id as contact_id,d.owner_id,d.pipeline_id,
               d.stage_id,s.name as stage_name,d.outcome,cast(trim_scale(d.amount) as text) as amount,
               d.currency,d.close_date,d.lost_reason,d.created_at,d.archived_at,d.version,d.details,d.requirements,d.delivery_team
        from deals d
        join pipelines p on p.tenant_id=d.tenant_id and p.id=d.pipeline_id
        join pipeline_stages s on s.tenant_id=p.tenant_id and s.pipeline_id=p.id and s.version=p.version and s.id=d.stage_id
        left join accounts a on a.tenant_id=d.tenant_id and a.id=d.account_id
        left join contacts c on c.tenant_id=d.tenant_id and c.id=d.contact_id
        where d.tenant_id=:tenant
        """;
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final FieldService fields;
    private final Cursors cursors;

    DealService(JdbcClient db,WorkspaceService workspaces,FieldService fields,Cursors cursors) {
        this.db = db;
        this.workspaces = workspaces;
        this.fields = fields;
        this.cursors = cursors;
    }

    private void authorize(Principal user,UUID tenant,UUID requestId,boolean unassigned) {
        var role = workspaces.scopeWorkspace(user,tenant,requestId!=null);
        if (!role.canAccessLeads() || (unassigned && !role.managesTeam())) throw denied();
        if (requestId!=null) {
            db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        }
    }

    public Cursors.Page<DealView> list(Principal user,UUID tenant,State state,Ownership ownership,int limit,
                               String after,UUID pipeline,UUID stage) {
        authorize(user,tenant,null,false);
        if (limit<1 || limit>100) throw invalid();
        Map<String,Object> params = new HashMap<>();
        params.put("tenant",tenant);
        String filter = switch (state) {
            case ACTIVE -> " and d.archived_at is null";
            case ARCHIVED -> " and d.archived_at is not null";
            case ALL -> "";
        };
        if (ownership==Ownership.UNASSIGNED) filter += " and d.owner_id is null";
        if (pipeline!=null) {
            filter += " and d.pipeline_id=:pipeline";
            params.put("pipeline",pipeline);
        }
        if (stage!=null) {
            filter += " and d.stage_id=:stage";
            params.put("stage",stage);
        }
        String scope = cursors.scope(user,tenant,"deals",state,ownership,pipeline,stage);
        var mark = cursors.read(scope,after);
        if (mark!=null) {
            params.put("time",mark.at());
            params.put("after",mark.id());
            filter += " and (d.created_at,d.id)<(:time,:after)";
        }
        var rows = db.sql(SELECT+filter+" order by d.created_at desc,d.id desc limit :limit")
            .params(params).param("limit",limit+1).query(DealView.class).list();
        return cursors.page(scope,rows,limit,row -> new Cursors.Mark(row.createdAt(),row.id()));
    }

    private DealView find(UUID tenant,UUID id) {
        return db.sql(SELECT+" and d.id=:id").param("tenant",tenant).param("id",id)
            .query(DealView.class).optional().orElseThrow(DealService::missing);
    }

    public DealView detail(Principal user,UUID tenant,UUID id) {
        authorize(user,tenant,null,false);
        return find(tenant,id);
    }

    public List<DealHistory> history(Principal user,UUID tenant,UUID id,Long after) {
        detail(user,tenant,id);
        if (after!=null && after<1) throw invalid();
        String cursor = after==null ? "" : " and h.version<:after";
        var query = db.sql("""
            select h.version,h.from_stage_id,prior.name as from_stage_name,h.to_stage_id,
                   target.name as to_stage_name,h.outcome,cast(trim_scale(h.amount) as text) as amount,
                   h.currency,h.close_date,h.lost_reason,h.created_at
            from deal_stage_history h
            left join pipeline_stages prior on prior.tenant_id=h.tenant_id and prior.pipeline_id=h.pipeline_id
              and prior.version=h.from_pipeline_version and prior.id=h.from_stage_id
            join pipeline_stages target on target.tenant_id=h.tenant_id and target.pipeline_id=h.pipeline_id
              and target.version=h.to_pipeline_version and target.id=h.to_stage_id
            where h.tenant_id=:tenant and h.deal_id=:id
            """+cursor+" order by h.version desc limit 100").param("tenant",tenant).param("id",id);
        if (after!=null) query.param("after",after);
        return query.query(DealHistory.class).list();
    }

    private Stage stage(UUID tenant,UUID pipeline,UUID target) {
        String condition = target==null ? " and s.position=1 and s.outcome='OPEN'" : " and s.id=:target";
        var statement = db.sql("""
            select s.id,s.version,s.outcome from pipeline_stages s join pipelines p
            on p.tenant_id=s.tenant_id and p.id=s.pipeline_id and p.version=s.version
            where p.tenant_id=:tenant and p.id=:pipeline
            """+condition).param("tenant",tenant).param("pipeline",pipeline);
        if (target!=null) statement.param("target",target);
        return statement.query(Stage.class).optional().orElseThrow(DealService::missing);
    }

    public DealView create(Principal user,UUID tenant,DealDraft input,UUID key,UUID requestId) {
        boolean unassigned = Boolean.TRUE.equals(input.unassigned());
        authorize(user,tenant,requestId,unassigned);
        String title = plain(input.title(),160);
        if ((input.accountId()==null)!=(input.contactId()==null) || input.pipelineId()==null) throw invalid();
        boolean briefOnly = input.accountId()==null;
        String details = briefText(input.details(),2000,briefOnly);
        String requirements = briefText(input.requirements(),2000,briefOnly);
        String team = briefText(input.deliveryTeam(),200,briefOnly);
        byte[] digest = fingerprint(input,title,unassigned);
        var prior = db.sql("select id,fingerprint from deals where tenant_id=? and created_by=actor_id() and request_key=?")
            .param(tenant).param(key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!MessageDigest.isEqual(digest,prior.get().fingerprint())) throw conflict();
            return find(tenant,prior.get().id());
        }
        boolean linked = briefOnly || db.sql("""
            select a.archived_at is null and c.archived_at is null and c.account_id is not distinct from a.id
            from accounts a join contacts c on c.tenant_id=a.tenant_id
            where a.tenant_id=? and a.id=? and c.id=?
            """).param(tenant).param(input.accountId()).param(input.contactId())
            .query(Boolean.class).optional().orElseThrow(DealService::missing);
        if (!linked) throw conflict();
        Stage first = stage(tenant,input.pipelineId(),null);
        UUID id = db.sql("""
            insert into deals(tenant_id,owner_id,created_by,title,account_id,contact_id,pipeline_id,pipeline_version,
                              stage_id,request_key,fingerprint,details,requirements,delivery_team)
            values (:tenant,case when :unassigned then null else
                    (select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE') end,
                    actor_id(),:title,:account,:contact,:pipeline,:revision,:stage,:key,:digest,:details,:requirements,:team) returning id
            """).param("tenant",tenant).param("unassigned",unassigned).param("title",title)
            .param("account",input.accountId()).param("contact",input.contactId()).param("pipeline",input.pipelineId())
            .param("revision",first.version()).param("stage",first.id()).param("key",key).param("digest",digest)
            .param("details",details).param("requirements",requirements).param("team",team)
            .query(UUID.class).single();
        fields.save(tenant,"deals",id,input.customFields());
        return find(tenant,id);
    }

    private DealView mutable(Principal user,UUID tenant,UUID id,Long version,UUID requestId) {
        authorize(user,tenant,requestId,false);
        DealView current = find(tenant,id);
        if (version==null || version<1) throw invalid();
        if (version!=current.version() || current.archivedAt()!=null) throw conflict();
        return current;
    }

    private void change(UUID tenant,DealView current,String assignments,Map<String,Object> params) {
        int count = db.sql("update deals set "+assignments+",version=version+1 "+
            "where tenant_id=:tenant and id=:id and version=:version and archived_at is null")
            .params(params).param("tenant",tenant).param("id",current.id()).param("version",current.version()).update();
        if (count!=1) throw conflict();
    }

    public DealView archive(Principal user,UUID tenant,UUID id,Long version,UUID requestId) {
        DealView current = mutable(user,tenant,id,version,requestId);
        change(tenant,current,"archived_at=clock_timestamp()",Map.of());
        return find(tenant,id);
    }

    public DealView edit(Principal user,UUID tenant,UUID id,DealEdit input,UUID requestId) {
        DealView current = mutable(user,tenant,id,input.version(),requestId);
        change(tenant,current,"title=:title",Map.of("title",plain(input.title(),160)));
        fields.save(tenant,"deals",id,input.customFields());
        return find(tenant,id);
    }

    public DealView move(Principal user,UUID tenant,UUID id,DealMove input,UUID requestId) {
        DealView current = mutable(user,tenant,id,input.version(),requestId);
        if (input.stageId()==null) throw invalid();
        if (current.stageId().equals(input.stageId())) throw conflict();
        Stage next = stage(tenant,current.pipelineId(),input.stageId());
        Closing closing = closing(next.outcome(),input);
        Map<String,Object> params = new HashMap<>();
        params.put("stage",next.id());
        params.put("revision",next.version());
        params.put("outcome",next.outcome());
        params.put("amount",closing.amount());
        params.put("currency",closing.currency());
        params.put("date",closing.date());
        params.put("reason",closing.reason());
        change(tenant,current,"""
            stage_id=:stage,pipeline_version=:revision,outcome=:outcome,amount=:amount,
            currency=:currency,close_date=:date,lost_reason=:reason
            """,params);
        return find(tenant,id);
    }

    private static Closing closing(String outcome,DealMove input) {
        if (!outcome.equals("WON")) {
            if (input.amount()!=null || input.currency()!=null || input.closeDate()!=null) throw invalid();
            if (outcome.equals("LOST")) return new Closing(null,null,null,plain(input.lostReason(),500));
            if (input.lostReason()!=null) throw invalid();
            return new Closing(null,null,null,null);
        }
        if (input.lostReason()!=null || !(input.amount() instanceof String amount)
            || !amount.matches("(0|[1-9][0-9]{0,14})([.][0-9]{1,4})?")
            || input.currency()==null || !input.currency().matches("[A-Z]{3}")
            || input.closeDate()==null || !input.closeDate().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid();
        try {
            BigDecimal value = new BigDecimal(amount);
            Currency currency = Currency.getInstance(input.currency());
            LocalDate date = LocalDate.parse(input.closeDate());
            if (value.signum()<=0 || currency.getDefaultFractionDigits()<0 || date.getYear()<1) throw invalid();
            return new Closing(value,currency.getCurrencyCode(),date,null);
        } catch (IllegalArgumentException | DateTimeParseException failure) {
            throw invalid();
        }
    }

    private static String plain(String text,int limit) {
        if (text==null || text.isBlank() || text.strip().length()>limit ||
            text.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.SURROGATE)) throw invalid();
        return text.strip();
    }

    private static String briefText(String value,int limit,boolean required) {
        if (value==null && !required) return null;
        if (value==null || value.isBlank() || value.length()>limit ||
            value.codePoints().anyMatch(c -> Character.isISOControl(c) && c!='\n' && c!='\r' && c!='\t')) throw invalid();
        return value.strip();
    }

    private static byte[] fingerprint(DealDraft input,String title,boolean unassigned) {
        String material = String.join("\u0000",title,Objects.toString(input.accountId(),""),Objects.toString(input.contactId(),""),
            input.pipelineId().toString(),Boolean.toString(unassigned))+FieldService.fingerprintSuffix(input.customFields());
        if(input.details()!=null || input.requirements()!=null || input.deliveryTeam()!=null)
            material += String.join("\u0000","", Objects.toString(input.details(),""), Objects.toString(input.requirements(),""), Objects.toString(input.deliveryTeam(),""));
        try {
            return MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
