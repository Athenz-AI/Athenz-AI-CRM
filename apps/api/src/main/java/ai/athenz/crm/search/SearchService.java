package ai.athenz.crm.search;

import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Finds text in names, companies, emails, domains and deal titles. Row policies apply to matches and totals alike. */
@Service
@Transactional
class SearchService {
    record SearchQuery(String text,String kind,Boolean archived) {}
    record SearchHit(UUID id,String title,String detail,boolean archived) {}
    record SearchGroup(String kind,long total,List<SearchHit> hits) {}
    private record Row(UUID id,String title,String detail,boolean archived,long total) {}
    private static final Map<String,String> TABLES=new LinkedHashMap<>();
    static {
        TABLES.put("leads","select id,name as title,concat_ws(' · ',nullif(company,''),nullif(email,'')) as detail,archived_at,created_at,concat_ws(chr(10),name,company,email,email_key,domain) as content from leads where tenant_id=:tenant and merged_at is null");
        TABLES.put("contacts","select id,name as title,email as detail,archived_at,created_at,concat_ws(chr(10),name,email,email_key) as content from contacts where tenant_id=:tenant");
        TABLES.put("accounts","select id,name as title,domain as detail,archived_at,created_at,concat_ws(chr(10),name,domain) as content from accounts where tenant_id=:tenant");
        TABLES.put("deals","select id,title,outcome as detail,archived_at,created_at,title as content from deals where tenant_id=:tenant");
    }
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    SearchService(JdbcClient db,WorkspaceService workspaces) { this.db=db; this.workspaces=workspaces; }

    public List<SearchGroup> search(Principal user,UUID tenant,SearchQuery input) {
        if(!workspaces.scopeWorkspace(user,tenant,false).canAccessLeads()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        String text=input.text()==null?"":input.text().strip().toLowerCase(Locale.ROOT);
        if(text.codePointCount(0,text.length())<2||text.length()>100||text.codePoints().anyMatch(Character::isISOControl)
            ||(input.kind()!=null&&!TABLES.containsKey(input.kind()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var groups=new ArrayList<SearchGroup>();
        for(var table:TABLES.entrySet()) {
            if(input.kind()!=null&&!input.kind().equals(table.getKey())) continue;
            // position() treats % and _ as ordinary characters.
            var rows=db.sql("select id,title,detail,archived_at is not null as archived,count(*) over() as total from ("+table.getValue()+
                    ") found where position(:text in lower(content))>0"+(Boolean.TRUE.equals(input.archived())?"":" and archived_at is null")+
                    " order by position(:text in lower(title))=1 desc,created_at desc,id limit :size")
                .param("tenant",tenant).param("text",text).param("size",input.kind()==null?5:25).query(Row.class).list();
            groups.add(new SearchGroup(table.getKey(),rows.isEmpty()?0:rows.getFirst().total(),
                rows.stream().map(r->new SearchHit(r.id,r.title,r.detail,r.archived)).toList()));
        }
        return groups;
    }
}
