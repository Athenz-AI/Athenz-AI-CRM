package ai.athenz.crm.access;

import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
class AccessService {
    record TeamDraft(String name,List<UUID> memberIds) {}
    record TeamEdit(String name,List<UUID> memberIds,Long version) {}
    record TeamView(UUID id,String name,long version,List<UUID> memberIds) {}
    record RecordAccess(@JsonProperty(required=true) UUID ownerId,Long version,List<UUID> memberIds) {}
    private record Receipt(UUID id,byte[] fingerprint) {}

    private static final String TEAMS = """
        select t.id,t.name,t.version,array(
          select tm.member_id from sales_team_members tm
          join members m on m.tenant_id=tm.tenant_id and m.id=tm.member_id
          where tm.tenant_id=t.tenant_id and tm.team_id=t.id and m.status='ACTIVE'
          order by tm.member_id
        ) as member_ids from sales_teams t where t.tenant_id=:tenant
        """;
    private final WorkspaceService workspaces;
    private final JdbcClient db;

    AccessService(WorkspaceService workspaces,JdbcClient db) {
        this.workspaces = workspaces;
        this.db = db;
    }

    private void authorize(Principal user,UUID tenant,UUID requestId) {
        if (!workspaces.scopeWorkspace(user,tenant,requestId!=null).managesTeam()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (requestId!=null) {
            db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        }
    }

    public List<TeamView> listTeams(Principal user,UUID tenant,UUID after) {
        authorize(user,tenant,null);
        if (after!=null) team(tenant,after);
        return teams(tenant,after==null ? "" : " and t.id>:bound",after);
    }

    private TeamView team(UUID tenant,UUID id) {
        return teams(tenant," and t.id=:bound",id).stream().findFirst().orElseThrow(AccessService::missing);
    }

    private List<TeamView> teams(UUID tenant,String condition,UUID bound) {
        var query = db.sql(TEAMS+condition+" order by t.id limit 100").param("tenant",tenant);
        if (bound!=null) query.param("bound",bound);
        return query.query((rs,n) -> new TeamView(rs.getObject("id",UUID.class),rs.getString("name"),
            rs.getLong("version"),List.of((UUID[])rs.getArray("member_ids").getArray()))).list();
    }

    public TeamView createTeam(Principal user,UUID tenant,TeamDraft draft,UUID key,UUID requestId) {
        authorize(user,tenant,requestId);
        String name = teamName(draft.name());
        List<UUID> ids = uniqueMembers(draft.memberIds());
        byte[] fingerprint = fingerprint(name,ids);
        var prior = db.sql("""
            select id,fingerprint from sales_teams
            where tenant_id=:tenant and created_by=actor_id() and request_key=:key
            """).param("tenant",tenant).param("key",key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!MessageDigest.isEqual(prior.get().fingerprint(),fingerprint)) throw conflict();
            return team(tenant,prior.get().id());
        }
        validateMembers(tenant,ids,null);
        UUID id = db.sql("""
            insert into sales_teams(tenant_id,name,created_by,request_key,fingerprint)
            values (:tenant,:name,actor_id(),:key,:fingerprint) returning id
            """).param("tenant",tenant).param("name",name).param("key",key)
            .param("fingerprint",fingerprint).query(UUID.class).single();
        addTeamMembers(tenant,id,ids);
        return team(tenant,id);
    }

    public TeamView editTeam(Principal user,UUID tenant,UUID id,TeamEdit edit,UUID requestId) {
        authorize(user,tenant,requestId);
        TeamView previous = team(tenant,id);
        checkVersion(edit.version(),previous.version());
        String name = teamName(edit.name());
        List<UUID> ids = uniqueMembers(edit.memberIds());
        validateMembers(tenant,ids,null);
        int changed = db.sql("""
            update sales_teams set name=:name,version=version+1
            where tenant_id=:tenant and id=:id and version=:version
            """).param("name",name).param("tenant",tenant).param("id",id)
            .param("version",edit.version()).update();
        if (changed!=1) throw conflict();
        List<UUID> removed = difference(previous.memberIds(),ids);
        if (!removed.isEmpty()) {
            db.sql("delete from sales_team_members where tenant_id=:tenant and team_id=:id and member_id in (:ids)")
                .param("tenant",tenant).param("id",id).param("ids",removed).update();
        }
        addTeamMembers(tenant,id,difference(ids,previous.memberIds()));
        return team(tenant,id);
    }

    private void addTeamMembers(UUID tenant,UUID id,List<UUID> ids) {
        if (ids.isEmpty()) return;
        int added = db.sql("""
            insert into sales_team_members(tenant_id,team_id,member_id)
            select tenant_id,:id,id from members where tenant_id=:tenant and status='ACTIVE' and id in (:ids)
            """).param("tenant",tenant).param("id",id).param("ids",ids).update();
        if (added!=ids.size()) throw conflict();
    }

    public RecordAccess getAccess(Principal user,UUID tenant,String kind,UUID id) {
        authorize(user,tenant,null);
        return access(tenant,table(kind),id);
    }

    private static String table(String kind) {
        return switch (kind) {
            case "leads" -> "leads";
            case "accounts" -> "accounts";
            case "contacts" -> "contacts";
            case "deals" -> "deals";
            default -> throw missing();
        };
    }

    private RecordAccess access(UUID tenant,String table,UUID id) {
        return db.sql("""
            select r.owner_id,r.version,array(
              select s.member_id from record_shares s
              join members m on m.tenant_id=s.tenant_id and m.id=s.member_id
              where s.tenant_id=r.tenant_id and s.kind=:kind and s.record_id=r.id and m.status='ACTIVE'
              order by s.member_id
            ) as member_ids from %s r where r.tenant_id=:tenant and r.id=:id
            """.formatted(table)).param("tenant",tenant).param("id",id).param("kind",table)
            .query((rs,n) -> new RecordAccess(rs.getObject("owner_id",UUID.class),rs.getLong("version"),
                List.of((UUID[])rs.getArray("member_ids").getArray()))).optional().orElseThrow(AccessService::missing);
    }

    public RecordAccess editAccess(Principal user,UUID tenant,String kind,UUID id,RecordAccess edit,UUID requestId) {
        authorize(user,tenant,requestId);
        String table = table(kind);
        RecordAccess previous = access(tenant,table,id);
        checkVersion(edit.version(),previous.version());
        List<UUID> ids = uniqueMembers(edit.memberIds());
        validateMembers(tenant,ids,edit.ownerId());
        String active = table.equals("leads") ? " and merged_at is null" : "";
        int changed = db.sql("update "+table+" set owner_id=:owner,version=version+1 "+
                "where tenant_id=:tenant and id=:id and version=:version and archived_at is null"+active)
            .param("owner",edit.ownerId()).param("tenant",tenant).param("id",id)
            .param("version",edit.version()).update();
        if (changed!=1) throw conflict();
        List<UUID> removed = difference(previous.memberIds(),ids);
        if (!removed.isEmpty()) {
            db.sql("""
                delete from record_shares
                where tenant_id=:tenant and kind=:kind and record_id=:id and member_id in (:ids)
                """).param("tenant",tenant).param("kind",table).param("id",id).param("ids",removed).update();
        }
        List<UUID> added = difference(ids,previous.memberIds());
        if (!added.isEmpty()) {
            int count = db.sql("""
                insert into record_shares(tenant_id,kind,record_id,member_id)
                select tenant_id,:kind,:id,id from members where tenant_id=:tenant and status='ACTIVE' and id in (:ids)
                """).param("tenant",tenant).param("kind",table).param("id",id).param("ids",added).update();
            if (count!=added.size()) throw conflict();
        }
        return access(tenant,table,id);
    }

    private static List<UUID> difference(List<UUID> ids,List<UUID> retained) {
        return ids.stream().filter(id -> !retained.contains(id)).toList();
    }

    private static String teamName(String name) {
        if (name==null || name.isBlank() || name.length()>80 ||
                name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.SURROGATE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return name.strip();
    }

    private static List<UUID> uniqueMembers(List<UUID> ids) {
        if (ids==null || ids.size()>100 || ids.stream().anyMatch(java.util.Objects::isNull) ||
                new HashSet<>(ids).size()!=ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return ids.stream().sorted().toList();
    }

    private void validateMembers(UUID tenant,List<UUID> ids,UUID owner) {
        var targets = new HashSet<>(ids);
        if (owner!=null) targets.add(owner);
        if (targets.isEmpty()) return;
        int count = db.sql("""
            select count(*) from members where tenant_id=:tenant and status='ACTIVE'
              and role in ('OWNER','ADMIN','MANAGER','REP') and id in (:targets)
            """).param("tenant",tenant).param("targets",targets).query(Integer.class).single();
        if (count!=targets.size()) throw missing();
    }

    private static void checkVersion(Long version,long current) {
        if (version==null || version<1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (version!=current) throw conflict();
    }

    private static byte[] fingerprint(String name,List<UUID> ids) {
        try {
            return MessageDigest.getInstance("SHA-256").digest((name+"\n"+ids).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
}
