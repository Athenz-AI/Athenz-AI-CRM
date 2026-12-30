package ai.athenz.crm.activity;

import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.Cursors.*;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static ai.athenz.crm.activity.Inputs.*;

@Service
@Transactional
class ActivityService {
    record ActivityDraft(String type,String subject,String body,OffsetDateTime occurredAt) {}
    record ActivityView(UUID id,String kind,UUID recordId,String type,String subject,String body,OffsetDateTime occurredAt,
                        String actor,OffsetDateTime createdAt) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private static final Set<String> TYPES=Set.of("NOTE","CALL","MEETING");
    private static final String SELECT="""
        select a.id,a.kind,a.record_id,a.type,a.subject,a.body,a.occurred_at,workspace_person(a.actor) as actor,a.created_at from activities a
        """;
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final Cursors cursors;

    ActivityService(JdbcClient db,WorkspaceService workspaces,Cursors cursors) {
        this.db=db; this.workspaces=workspaces; this.cursors=cursors;
    }

    private void authorize(Principal user,UUID tenant,String kind,UUID record,boolean write) {
        if(!workspaces.scopeWorkspace(user,tenant,write).canAccessLeads()) throw error(HttpStatus.FORBIDDEN);
        visible(db,kind,record);
    }

    public ActivityView add(Principal user,UUID tenant,String kind,UUID record,ActivityDraft input,UUID key,UUID requestId) {
        authorize(user,tenant,kind,record,true);
        if(input.type()==null||!TYPES.contains(input.type())) throw error(HttpStatus.BAD_REQUEST);
        String subject=text(input.subject(),160,true),body=text(input.body(),4000,false);
        var now=OffsetDateTime.now();
        // Something that has not happened yet is a task, not history.
        if(input.occurredAt()==null||input.occurredAt().isAfter(now.plusMinutes(4))||input.occurredAt().getYear()<2000) throw error(HttpStatus.BAD_REQUEST);
        byte[] digest=digest(kind,record,input.type(),subject,body,input.occurredAt().toInstant());
        var prior=db.sql("select id,fingerprint from activities where tenant_id=? and actor=actor_id() and request_key=?")
            .param(tenant).param(key).query(Receipt.class).optional();
        UUID id;
        if(prior.isPresent()) {
            same(prior.get().fingerprint(),digest);
            id=prior.get().id();
        } else id=db.sql("""
            insert into activities(tenant_id,kind,record_id,type,subject,body,occurred_at,actor,request_key,request_id,fingerprint)
            values (?,?,?,?,?,?,?,actor_id(),?,?,?) returning id
            """).param(tenant).param(kind).param(record).param(input.type()).param(subject).param(body).param(input.occurredAt())
            .param(key).param(requestId).param(digest).query(UUID.class).single();
        return db.sql(SELECT+" where a.tenant_id=? and a.id=?").param(tenant).param(id).query(ActivityView.class).single();
    }

    public Page<ActivityView> timeline(Principal user,UUID tenant,String kind,UUID record,String after,int limit) {
        authorize(user,tenant,kind,record,false);
        if(limit<1||limit>100) throw error(HttpStatus.BAD_REQUEST);
        String scope=cursors.scope(user,tenant,"timeline",kind,record);
        Mark mark=cursors.read(scope,after);
        var query=db.sql(SELECT+" join timeline_records(:kind,:record) r on r.kind=a.kind and r.id=a.record_id where a.tenant_id=:tenant"+
            (mark==null?"":" and (a.occurred_at,a.id)<(:at,:id)")+" order by a.occurred_at desc,a.id desc limit :size")
            .param("kind",kind).param("record",record).param("tenant",tenant).param("size",limit+1);
        if(mark!=null) query.param("at",mark.at()).param("id",mark.id());
        return cursors.page(scope,query.query(ActivityView.class).list(),limit,row->new Mark(row.occurredAt(),row.id()));
    }
}
