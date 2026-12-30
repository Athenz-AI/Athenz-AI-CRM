package ai.athenz.crm.audit;

import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** CSV export and the audit view. */
@Service
@Transactional
class DataService {
    static final int MAX_EXPORT=50000;
    record ExportRequest(String state) {}
    record AuditEvent(UUID id,OffsetDateTime at,String operation,String kind,UUID resourceId,String person,List<String> changedFields,String detail,UUID requestId) {}
    private static final Set<String> AREAS=Set.of("members","leads","contacts","accounts","deals","tasks","access","settings","outreach","data");
    // Only these columns can leave the CRM. Internal keys, fingerprints and custom fields are not included.
    private static final Map<String,List<String>> COLUMNS=Map.of(
        "leads",List.of("name","company","email","phone","domain","source","channel","permission_basis","provenance","owner","created_at","archived_at"),
        "contacts",List.of("name","email","phone","account","provenance","owner","created_at","archived_at"),
        "accounts",List.of("name","domain","industry","location","service_fit","owner","created_at","archived_at"),
        "deals",List.of("title","account","contact","stage","outcome","amount","currency","close_date","lost_reason","owner","created_at","archived_at"));
    private static final Map<String,String> EXTRA=Map.of("leads","","accounts","",
        "contacts",",(select a.name from accounts a where a.tenant_id=r.tenant_id and a.id=r.account_id) as account",
        "deals",",(select a.name from accounts a where a.tenant_id=r.tenant_id and a.id=r.account_id) as account,(select c.name from contacts c where c.tenant_id=r.tenant_id and c.id=r.contact_id) as contact"+
            ",(select s.name from pipeline_stages s join pipelines p on p.tenant_id=s.tenant_id and p.id=s.pipeline_id and p.version=s.version where s.tenant_id=r.tenant_id and s.pipeline_id=r.pipeline_id and s.id=r.stage_id) as stage");
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final Cursors cursors;
    DataService(JdbcClient db,WorkspaceService workspaces,Cursors cursors) { this.db=db; this.workspaces=workspaces; this.cursors=cursors; }

    private static ResponseStatusException error(HttpStatus status) { return new ResponseStatusException(status); }

    /** Representatives cannot export. Managers export what they can see, and every export is recorded. */
    public String export(Principal user,UUID tenant,String kind,ExportRequest input,UUID requestId) {
        Role role=workspaces.scopeWorkspace(user,tenant,false);
        if(!Set.of(Role.OWNER,Role.ADMIN,Role.MANAGER).contains(role)) throw error(HttpStatus.FORBIDDEN);
        var columns=COLUMNS.get(kind);
        if(columns==null) throw error(HttpStatus.NOT_FOUND);
        String filter=switch(String.valueOf(input.state())) {
            case "ACTIVE" -> " and r.archived_at is null";
            case "ARCHIVED" -> " and r.archived_at is not null";
            case "ALL" -> "";
            default -> throw error(HttpStatus.BAD_REQUEST);
        };
        if(kind.equals("leads")) filter+=" and r.merged_at is null";
        String sql="select "+String.join(",",columns)+" from (select r.*,case when r.owner_id is null then '' else workspace_member(r.owner_id) end as owner"+EXTRA.get(kind)+
            " from "+kind+" r where r.tenant_id=?"+filter+") x order by created_at desc,id desc limit "+(MAX_EXPORT+1);
        var csv=new StringBuilder(String.join(",",columns)).append("\r\n");
        var count=new int[1];
        db.sql(sql).param(tenant).query(rs->{
            count[0]++;
            for(int i=1;i<=columns.size();i++) csv.append(i==1?"":",").append(cell(rs.getString(i)));
            csv.append("\r\n");
        });
        if(count[0]>MAX_EXPORT) throw error(HttpStatus.CONTENT_TOO_LARGE);
        db.sql("insert into export_audit(tenant_id,actor,kind,state,columns,row_count,request_id) values (?,actor_id(),?,?,?,?,?)")
            .param(tenant).param(kind).param(input.state()).param(columns.toArray(String[]::new)).param(count[0]).param(requestId).update();
        return csv.toString();
    }

    /** Quotes every value and disarms anything a spreadsheet would run as a formula. */
    static String cell(String value) {
        if(value==null||value.isEmpty()) return "";
        String text=value.strip().isEmpty()?value:"=+-@\t\r＝＋－＠".indexOf(value.stripLeading().charAt(0))>=0||"\t\r".indexOf(value.charAt(0))>=0?"'"+value:value;
        return '"'+text.replace("\"","\"\"")+'"';
    }

    public Cursors.Page<AuditEvent> events(Principal user,UUID tenant,String area,String after,int limit) {
        if(!workspaces.scopeWorkspace(user,tenant,false).managesTeam()) throw error(HttpStatus.FORBIDDEN);
        if(limit<1||limit>100||(area!=null&&!AREAS.contains(area))) throw error(HttpStatus.BAD_REQUEST);
        String scope=cursors.scope(user,tenant,"audit",area);
        var mark=cursors.read(scope,after);
        // Each source returns a few extra rows, because several events can share one instant.
        var query=db.sql("select * from sales_audit(:area,cast(:upto as timestamptz),:reach)"+(mark==null?"":" where (at,id)<(:upto,:id)")+" order by at desc,id desc limit :size")
            .param("area",area).param("upto",mark==null?null:mark.at()).param("reach",limit+100).param("size",limit+1);
        if(mark!=null) query.param("id",mark.id());
        return cursors.page(scope,query.query((rs,n)->new AuditEvent(rs.getObject("id",UUID.class),rs.getObject("at",OffsetDateTime.class),rs.getString("operation"),
            rs.getString("kind"),rs.getObject("resource_id",UUID.class),rs.getString("person"),List.of((String[])rs.getArray("changed_fields").getArray()),
            rs.getString("detail"),rs.getObject("request_id",UUID.class))).list(),limit,row->new Cursors.Mark(row.at(),row.id()));
    }
}
