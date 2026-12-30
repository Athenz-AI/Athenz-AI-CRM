package ai.athenz.crm.outreach;

import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Records opt-outs. The database applies them to every matching person and cancels their active outreach. */
@Service
@Transactional
class OutreachService {
    record OptOut(String channel,String reason) {}
    record OutreachRestore(String reason,String evidence) {}
    record OutreachStatus(boolean optedOut,int cancelledRuns,int inFlight) {}
    record OutreachEvent(UUID id,String operation,String channel,String reason,String evidence,String actor,OffsetDateTime createdAt) {}
    private static final Set<String> CHANNELS=Set.of("EMAIL","PHONE","LIVE_CALL","WEB","IN_PERSON","OTHER");

    private final JdbcClient db;
    private final WorkspaceService workspaces;

    OutreachService(JdbcClient db,WorkspaceService workspaces) {
        this.db=db;
        this.workspaces=workspaces;
    }

    public OutreachStatus optOut(Principal user,UUID tenant,String kind,UUID record,OptOut input,UUID requestId) {
        authorize(user,tenant,kind,record,true);
        if(input.channel()==null||!CHANNELS.contains(input.channel())) throw error(HttpStatus.BAD_REQUEST);
        return append(tenant,kind,record,"OPTED_OUT",input.channel(),text(input.reason(),1),"",requestId);
    }

    public OutreachStatus restore(Principal user,UUID tenant,String kind,UUID record,OutreachRestore input,UUID requestId) {
        if(!authorize(user,tenant,kind,record,true).managesTeam()) throw error(HttpStatus.FORBIDDEN);
        String reason=text(input.reason(),1);
        String evidence=text(input.evidence(),8);
        if(!blocked(kind,record)) throw error(HttpStatus.CONFLICT);
        return append(tenant,kind,record,"RESTORED",null,reason,evidence,requestId);
    }

    /** Reasons may describe records the caller cannot see, so history is limited to owners and admins. */
    public List<OutreachEvent> history(Principal user,UUID tenant,String kind,UUID record) {
        if(!authorize(user,tenant,kind,record,false).managesTeam()) throw error(HttpStatus.FORBIDDEN);
        return db.sql("""
            select e.id,e.operation,coalesce(e.channel,'') as channel,e.reason,e.evidence,
              coalesce((select m.email from members m where m.tenant_id=e.tenant_id and m.actor=e.actor
                order by m.created_at desc limit 1),'') as actor,e.created_at
            from outreach_events e where e.tenant_id=? and e.%s=? order by e.created_at desc,e.id limit 100
            """.formatted(column(kind))).param(tenant).param(record).query(OutreachEvent.class).list();
    }

    private Role authorize(Principal user,UUID tenant,String kind,UUID record,boolean write) {
        Role role=workspaces.scopeWorkspace(user,tenant,write);
        if(!role.canAccessLeads()) throw error(HttpStatus.FORBIDDEN);
        column(kind);
        if(!db.sql("select field_record_visible(?,?,false)").param(kind).param(record).query(Boolean.class).single())
            throw error(HttpStatus.NOT_FOUND);
        return role;
    }

    private OutreachStatus append(UUID tenant,String kind,UUID record,String operation,String channel,
                                  String reason,String evidence,UUID requestId) {
        var event=db.sql("""
            insert into outreach_events(tenant_id,operation,%s,channel,reason,evidence,actor,request_id)
            values (?,?,?,?,?,?,actor_id(),?) returning cancelled_runs,in_flight
            """.formatted(column(kind))).param(tenant).param(operation).param(record).param(channel)
            .param(reason).param(evidence).param(requestId)
            .query((rs,n)->new int[]{rs.getInt(1),rs.getInt(2)}).single();
        return new OutreachStatus(blocked(kind,record),event[0],event[1]);
    }

    private boolean blocked(String kind,UUID record) {
        return db.sql("select outreach_blocked(?,?)").param(kind).param(record).query(Boolean.class).single();
    }

    private static String column(String kind) {
        return switch(kind) {
            case "leads" -> "lead_id";
            case "contacts" -> "contact_id";
            default -> throw error(HttpStatus.NOT_FOUND);
        };
    }

    private static String text(String value,int minimum) {
        String cleaned=value==null?"":value.strip();
        if(cleaned.length()<minimum||cleaned.length()>500||cleaned.codePoints().anyMatch(Character::isISOControl))
            throw error(HttpStatus.BAD_REQUEST);
        return cleaned;
    }

    private static ResponseStatusException error(HttpStatus status) { return new ResponseStatusException(status); }
}
