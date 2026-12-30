package ai.athenz.crm.activity;

import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.Cursors.*;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static ai.athenz.crm.activity.Inputs.*;

@Service
@Transactional
class TaskService {
    enum Status { OPEN, DONE, CANCELLED, ALL }
    enum Due { ALL, OVERDUE, TODAY, UPCOMING }
    enum Owner { MINE, ALL }
    record TaskDraft(String title,String details,String type,String priority,String dueDate,UUID assigneeId,String kind,UUID recordId) {}
    record TaskEdit(Long version,String title,String details,String type,String priority,String dueDate,UUID assigneeId) {}
    record TaskMove(Long version,String status) {}
    record TaskView(UUID id,String title,String details,String type,String priority,LocalDate dueDate,String status,boolean overdue,
                    UUID assigneeId,String assignee,String kind,UUID recordId,String recordTitle,OffsetDateTime createdAt,
                    OffsetDateTime completedAt,long version) {}
    record Assignee(UUID id,String email) {}
    record TaskCounts(long overdue,long today,long upcoming) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private static final Set<String> TYPES=Set.of("CALL","EMAIL","MEETING","TODO"),PRIORITIES=Set.of("LOW","NORMAL","HIGH");
    // Names come from the caller's own view of the record, so a hidden record stays unnamed and unlinked.
    private static final String SELECT="""
        select t.id,t.title,t.details,t.type,t.priority,t.due_date,t.status,(t.status='OPEN' and t.due_date<:today) as overdue,
          t.assignee_id,workspace_member(t.assignee_id) as assignee,
          case when coalesce(l.id,a.id,c.id,d.id) is not null then t.kind end as kind,coalesce(l.id,a.id,c.id,d.id) as record_id,
          coalesce(l.name,a.name,c.name,d.title) as record_title,t.created_at,t.completed_at,t.version
        from tasks t
        left join leads l on l.tenant_id=t.tenant_id and l.id=t.lead_id
        left join accounts a on a.tenant_id=t.tenant_id and a.id=t.account_id
        left join contacts c on c.tenant_id=t.tenant_id and c.id=t.contact_id
        left join deals d on d.tenant_id=t.tenant_id and d.id=t.deal_id
        where t.tenant_id=:tenant
        """;
    private static final String MINE=" and t.assignee_id=(select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE')";
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final Cursors cursors;

    TaskService(JdbcClient db,WorkspaceService workspaces,Cursors cursors) {
        this.db=db; this.workspaces=workspaces; this.cursors=cursors;
    }

    private void authorize(Principal user,UUID tenant,UUID requestId) {
        if(!workspaces.scopeWorkspace(user,tenant,requestId!=null).canAccessLeads()) throw error(HttpStatus.FORBIDDEN);
        if(requestId!=null) db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
    }

    public List<Assignee> assignees(Principal user,UUID tenant) {
        authorize(user,tenant,null);
        return db.sql("select id,email from task_people() order by email limit 200").query(Assignee.class).list();
    }

    public TaskView create(Principal user,UUID tenant,TaskDraft input,UUID key,UUID requestId) {
        authorize(user,tenant,requestId);
        String title=text(input.title(),160,true),details=text(input.details(),2000,false);
        var due=due(input.dueDate());
        options(input.type(),input.priority());
        if((input.kind()==null)!=(input.recordId()==null)) throw error(HttpStatus.BAD_REQUEST);
        if(input.kind()!=null) visible(db,input.kind(),input.recordId());
        byte[] digest=digest(title,details,input.type(),input.priority(),due,input.assigneeId(),input.kind(),input.recordId());
        var prior=db.sql("select id,fingerprint from tasks where tenant_id=? and created_by=actor_id() and request_key=?")
            .param(tenant).param(key).query(Receipt.class).optional();
        if(prior.isPresent()) {
            same(prior.get().fingerprint(),digest);
            return find(tenant,prior.get().id());
        }
        UUID assignee=input.assigneeId()==null?self(tenant):assignable(input.assigneeId());
        UUID id=db.sql("""
            insert into tasks(tenant_id,title,details,type,priority,due_date,assignee_id,kind,record_id,created_by,request_key,fingerprint)
            values (?,?,?,?,?,?,?,?,?,actor_id(),?,?) returning id
            """).param(tenant).param(title).param(details).param(input.type()).param(input.priority()).param(due).param(assignee)
            .param(input.kind()).param(input.recordId()).param(key).param(digest).query(UUID.class).single();
        return find(tenant,id);
    }

    public TaskView detail(Principal user,UUID tenant,UUID id) {
        authorize(user,tenant,null);
        return find(tenant,id);
    }

    public TaskView edit(Principal user,UUID tenant,UUID id,TaskEdit input,UUID requestId) {
        authorize(user,tenant,requestId);
        var task=current(tenant,id,input.version());
        String title=text(input.title(),160,true),details=text(input.details(),2000,false);
        var due=due(input.dueDate());
        options(input.type(),input.priority());
        if(!task.status().equals("OPEN")||input.assigneeId()==null) throw error(input.assigneeId()==null?HttpStatus.BAD_REQUEST:HttpStatus.CONFLICT);
        if(!task.assigneeId().equals(input.assigneeId())) assignable(input.assigneeId());
        changed(db.sql("""
            update tasks set title=?,details=?,type=?,priority=?,due_date=?,assignee_id=?,version=version+1
            where tenant_id=? and id=? and version=?
            """).param(title).param(details).param(input.type()).param(input.priority()).param(due).param(input.assigneeId())
            .param(tenant).param(id).param(input.version()).update());
        // Handing a task to someone else can end the caller's own access to it.
        return db.sql(SELECT+" and t.id=:id").param("tenant",tenant).param("today",workspaces.today(tenant)).param("id",id)
            .query(TaskView.class).optional().orElse(null);
    }

    public TaskView move(Principal user,UUID tenant,UUID id,TaskMove input,UUID requestId) {
        authorize(user,tenant,requestId);
        var task=current(tenant,id,input.version());
        if(input.status()==null||!Set.of("OPEN","DONE","CANCELLED").contains(input.status())) throw error(HttpStatus.BAD_REQUEST);
        if(task.status().equals(input.status())) throw error(HttpStatus.CONFLICT);
        changed(db.sql("""
            update tasks set status=?,completed_at=case when ?='DONE' then clock_timestamp() end,version=version+1
            where tenant_id=? and id=? and version=?
            """).param(input.status()).param(input.status()).param(tenant).param(id).param(input.version()).update());
        return find(tenant,id);
    }

    public Page<TaskView> list(Principal user,UUID tenant,Status status,Due due,Owner owner,String kind,UUID record,String after,int limit) {
        authorize(user,tenant,null);
        if(limit<1||limit>100||(kind==null)!=(record==null)) throw error(HttpStatus.BAD_REQUEST);
        if(kind!=null) visible(db,kind,record);
        String scope=cursors.scope(user,tenant,"tasks",status,due,owner,kind,record);
        Mark mark=cursors.read(scope,after);
        var today=workspaces.today(tenant);
        String filter=(status==Status.ALL?"":" and t.status='"+status+"'")+(owner==Owner.MINE?MINE:"")+switch(due) {
            case ALL -> "";
            case OVERDUE -> " and t.due_date<:today";
            case TODAY -> " and t.due_date=:today";
            case UPCOMING -> " and t.due_date>:today";
        }+(kind==null?"":" and t.kind=:kind and t.record_id=:record")+(mark==null?"":" and (t.due_date,t.id)>(:from,:id)");
        var query=db.sql(SELECT+filter+" order by t.due_date,t.id limit :size").param("tenant",tenant).param("today",today).param("size",limit+1);
        if(kind!=null) query.param("kind",kind).param("record",record);
        if(mark!=null) query.param("from",mark.at().toLocalDate()).param("id",mark.id());
        return cursors.page(scope,query.query(TaskView.class).list(),limit,row->new Mark(row.dueDate().atStartOfDay().atOffset(ZoneOffset.UTC),row.id()));
    }

    public TaskCounts counts(Principal user,UUID tenant,Owner owner) {
        authorize(user,tenant,null);
        return db.sql("""
            select count(*) filter (where t.due_date<:today) as overdue,count(*) filter (where t.due_date=:today) as today,
              count(*) filter (where t.due_date>:today) as upcoming
            from tasks t where t.tenant_id=:tenant and t.status='OPEN'
            """+(owner==Owner.MINE?MINE:"")).param("tenant",tenant).param("today",workspaces.today(tenant)).query(TaskCounts.class).single();
    }

    private TaskView current(UUID tenant,UUID id,Long version) {
        var task=find(tenant,id);
        if(version==null||version<1) throw error(HttpStatus.BAD_REQUEST);
        if(task.version()!=version) throw error(HttpStatus.CONFLICT);
        return task;
    }
    private TaskView find(UUID tenant,UUID id) {
        return db.sql(SELECT+" and t.id=:id").param("tenant",tenant).param("today",workspaces.today(tenant)).param("id",id)
            .query(TaskView.class).optional().orElseThrow(()->error(HttpStatus.NOT_FOUND));
    }
    private UUID self(UUID tenant) {
        return db.sql("select id from members where tenant_id=? and actor=actor_id() and status='ACTIVE'").param(tenant).query(UUID.class).single();
    }
    private UUID assignable(UUID member) {
        if(!db.sql("select ? in (select assignable_members())").param(member).query(Boolean.class).single()) throw error(HttpStatus.NOT_FOUND);
        return member;
    }
    private static void changed(int rows) { if(rows!=1) throw error(HttpStatus.CONFLICT); }
    private static void options(String type,String priority) {
        if(type==null||!TYPES.contains(type)||priority==null||!PRIORITIES.contains(priority)) throw error(HttpStatus.BAD_REQUEST);
    }
    private static LocalDate due(String value) {
        try {
            var date=LocalDate.parse(value==null?"":value);
            if(date.getYear()<2000||date.getYear()>2100) throw error(HttpStatus.BAD_REQUEST);
            return date;
        } catch(DateTimeParseException invalid) { throw error(HttpStatus.BAD_REQUEST); }
    }
}
