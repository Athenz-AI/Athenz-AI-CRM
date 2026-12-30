package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Timeline, tasks, search, duplicate review and paging, for every role against every kind of access. */
@SpringBootTest
class SalesWorkIT {
    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    private final Principal owner=principal("owner");
    private MockMvc mvc;
    private UUID tenant;
    private String root;

    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant=workspaces.create(owner,"Sales work",randomUUID(),randomUUID());
        root="/v1/workspaces/"+tenant;
    }
    private static Principal principal(String label) {
        return new Principal("https://issuer.example.test",randomUUID().toString(),label+"-"+randomUUID().toString().substring(0,8)+"@example.test");
    }
    private ResultActions send(Principal user,MockHttpServletRequestBuilder request,String body) throws Exception {
        return mvc.perform(request.with(oidcLogin().idToken(t->t.issuer(user.issuer()).subject(user.subject()).claim("email",user.email())
            .claim("email_verified",true))).with(csrf()).header("Idempotency-Key",randomUUID()).contentType("application/json").content(body));
    }
    private ResultActions read(Principal user,String path) throws Exception { return send(user,get(root+path),""); }
    private static <T> T value(ResultActions result,String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(),path);
    }
    private Principal join(String label,Role role) {
        var user=principal(label);
        workspaces.invite(owner,tenant,user.email(),role,randomUUID(),randomUUID());
        workspaces.accept(user,tenant,randomUUID(),randomUUID());
        return user;
    }
    private String member(Principal user) throws Exception { return value(read(owner,"/members?q="+user.email()),"$[0].id"); }
    private String lead(Principal user,String name,String email,boolean unassigned) throws Exception {
        return value(send(user,post(root+"/leads"),"""
            {"name":"%s","company":"Harbour Studio","email":"%s","phone":"","domain":"","source":"OTHER","channel":"OTHER",
             "provenance":"Synthetic","permissionBasis":"UNKNOWN","unassigned":%s}
            """.formatted(name,email,unassigned)).andExpect(status().isCreated()),"$.id");
    }
    private String contact(Principal user,String name,String email,String account) throws Exception {
        return value(send(user,post(root+"/contacts"),"{\"name\":\"%s\",\"email\":\"%s\",\"provenance\":\"Synthetic\",\"accountId\":%s}"
            .formatted(name,email,account==null?"null":"\""+account+"\"")).andExpect(status().isCreated()),"$.id");
    }
    private ResultActions note(Principal user,String kind,String record,String subject) throws Exception {
        return send(user,post(root+"/activities/"+kind+"/"+record),
            "{\"type\":\"NOTE\",\"subject\":\"%s\",\"body\":\"Line one\\nline two\",\"occurredAt\":\"%s\"}".formatted(subject,OffsetDateTime.now().minusMinutes(1)));
    }
    private static String task(String title,LocalDate due,String extra) {
        return "{\"title\":\"%s\",\"type\":\"CALL\",\"priority\":\"HIGH\",\"dueDate\":\"%s\"%s}".formatted(title,due,extra);
    }
    private LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Kolkata")); }

    @Test void timelineIsAttributedAppendOnlyAndFollowsConversionAndMerge() throws Exception {
        String source=lead(owner,"Source","a@harbour.test",false),lead=lead(owner,"Client","b@harbour.test",false);
        note(owner,"leads",source,"Before merge").andExpect(status().isCreated()).andExpect(jsonPath("$.actor").value(owner.email()))
            .andExpect(jsonPath("$.body").value("Line one\nline two"));
        send(owner,post(root+"/leads/"+source+"/merge"),"{\"survivorId\":\"%s\",\"confirmation\":\"MERGE\"}".formatted(lead)).andExpect(status().isOk());
        note(owner,"leads",lead,"Before conversion").andExpect(status().isCreated());
        send(owner,post(root+"/leads/"+lead+"/qualification"),"{\"version\":1}").andExpect(status().isOk());
        var converted=send(owner,post(root+"/leads/"+lead+"/conversion"),"{\"version\":2,\"pipelineId\":\"%s\",\"dealTitle\":\"Harbour site\"}"
            .formatted(JsonPath.<String>read(read(owner,"/pipelines").andReturn().getResponse().getContentAsString(),"$[0].id"))).andExpect(status().isCreated());
        String deal=value(converted,"$.dealId"),contact=value(converted,"$.contactId"),account=value(converted,"$.accountId");
        note(owner,"deals",deal,"On the deal").andExpect(status().isCreated());
        for(String path:new String[]{"deals/"+deal,"contacts/"+contact,"accounts/"+account,"leads/"+lead})
            read(owner,"/activities/"+path).andExpect(jsonPath("$[*].subject",contains("On the deal","Before conversion","Before merge")));
        UUID key=randomUUID();
        String body="{\"type\":\"CALL\",\"subject\":\"Once\",\"occurredAt\":\"2026-01-02T03:04:05Z\"}";
        for(int i=0;i<2;i++) mvc.perform(post(root+"/activities/deals/"+deal).with(oidcLogin().idToken(t->t.issuer(owner.issuer()).subject(owner.subject())
            .claim("email",owner.email()).claim("email_verified",true))).with(csrf()).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isCreated());
        read(owner,"/activities/deals/"+deal).andExpect(jsonPath("$.length()").value(4)).andExpect(jsonPath("$[3].subject").value("Once"));
        for(String invalid:new String[]{body.replace("CALL","SMS"),body.replace("Once"," "),body.replace("2026-01-02",today().plusDays(2).toString()),"{}"})
            send(owner,post(root+"/activities/deals/"+deal),invalid).andExpect(status().isBadRequest());
        for(String change:new String[]{"update activities set subject='x'","delete from activities"})
            assertThatThrownBy(()->tx.executeWithoutResult(s->{ workspaces.scopeWorkspace(owner,tenant,true); db.execute(change); }))
                .hasRootCauseMessage("ERROR: permission denied for table activities");
    }

    @Test void tasksTrackDueDatesCompletionAndAuditedReassignment() throws Exception {
        var manager=join("manager",Role.MANAGER); var rep=join("rep",Role.REP); var outsider=join("outsider",Role.REP);
        send(owner,post(root+"/teams"),"{\"name\":\"Field\",\"memberIds\":[\"%s\",\"%s\"]}".formatted(member(manager),member(rep))).andExpect(status().isCreated());
        String lead=lead(rep,"Rowan","rowan@harbour.test",false);
        String late=value(send(rep,post(root+"/tasks"),task("Call Rowan",today().minusDays(1),",\"kind\":\"leads\",\"recordId\":\"%s\"".formatted(lead)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.overdue").value(true)).andExpect(jsonPath("$.assignee").value(rep.email()))
            .andExpect(jsonPath("$.recordTitle").value("Rowan")),"$.id");
        send(rep,post(root+"/tasks"),task("Today",today(),"")).andExpect(jsonPath("$.overdue").value(false));
        send(rep,post(root+"/tasks"),task("Later",today().plusDays(3),"")).andExpect(status().isCreated());
        read(rep,"/task-counts").andExpect(jsonPath("$.overdue").value(1)).andExpect(jsonPath("$.today").value(1)).andExpect(jsonPath("$.upcoming").value(1));
        read(rep,"/tasks?due=OVERDUE").andExpect(jsonPath("$[*].title",contains("Call Rowan")));
        read(rep,"/tasks").andExpect(jsonPath("$[*].title",contains("Call Rowan","Today","Later")));
        read(rep,"/tasks?kind=leads&record="+lead).andExpect(jsonPath("$.length()").value(1));
        read(manager,"/tasks?owner=ALL").andExpect(jsonPath("$.length()").value(3));
        read(manager,"/tasks").andExpect(jsonPath("$.length()").value(0));
        read(outsider,"/tasks?owner=ALL").andExpect(jsonPath("$.length()").value(0));
        read(outsider,"/tasks/"+late).andExpect(status().isNotFound());
        read(rep,"/assignees").andExpect(jsonPath("$[*].email",contains(rep.email())));
        read(manager,"/assignees").andExpect(jsonPath("$[*].email",containsInAnyOrder(rep.email(),manager.email())));

        String edit="{\"version\":1,\"title\":\"Call Rowan\",\"type\":\"CALL\",\"priority\":\"LOW\",\"dueDate\":\"%s\",\"assigneeId\":\"%s\"}";
        send(rep,put(root+"/tasks/"+late),edit.formatted(today(),member(outsider))).andExpect(status().isNotFound());
        send(manager,put(root+"/tasks/"+late),edit.formatted(today(),member(outsider))).andExpect(status().isNotFound());
        send(manager,put(root+"/tasks/"+late),edit.formatted(today(),member(manager))).andExpect(jsonPath("$.assignee").value(manager.email()))
            .andExpect(jsonPath("$.priority").value("LOW")).andExpect(jsonPath("$.version").value(2));
        send(manager,put(root+"/tasks/"+late),edit.formatted(today(),member(manager))).andExpect(status().isConflict());
        send(rep,patch(root+"/tasks/"+late),"{\"version\":2,\"status\":\"DONE\"}").andExpect(jsonPath("$.completedAt").isString()).andExpect(jsonPath("$.overdue").value(false));
        send(rep,patch(root+"/tasks/"+late),"{\"version\":3,\"status\":\"DONE\"}").andExpect(status().isConflict());
        send(rep,put(root+"/tasks/"+late),edit.formatted(today(),member(rep)).replace(":1,",":3,")).andExpect(status().isConflict());
        send(rep,patch(root+"/tasks/"+late),"{\"version\":3,\"status\":\"OPEN\"}").andExpect(jsonPath("$.completedAt").isEmpty());
        read(owner,"/tasks?status=DONE&owner=ALL").andExpect(jsonPath("$.length()").value(0));

        // An owner hands a linked task to someone who cannot see the lead. The task shows, the lead stays hidden.
        String private1=value(send(owner,post(root+"/tasks"),task("Prepare",today(),",\"kind\":\"leads\",\"recordId\":\"%s\",\"assigneeId\":\"%s\"".formatted(lead,member(outsider)))),"$.id");
        read(outsider,"/tasks/"+private1).andExpect(status().isOk()).andExpect(jsonPath("$.kind").isEmpty())
            .andExpect(jsonPath("$.recordId").isEmpty()).andExpect(jsonPath("$.recordTitle").isEmpty());
        for(String invalid:new String[]{task(" ",today(),""),task("x",today(),"").replace("CALL","FAX"),task("x",today(),"").replace("HIGH","URGENT"),
            "{\"title\":\"x\",\"type\":\"CALL\",\"priority\":\"LOW\",\"dueDate\":\"2026-02-30\"}",task("x",today(),",\"kind\":\"leads\"")})
            send(owner,post(root+"/tasks"),invalid).andExpect(status().isBadRequest());
        String target=member(outsider);
        assertThatThrownBy(()->tx.executeWithoutResult(s->{
            workspaces.scopeWorkspace(rep,tenant,true);
            db.queryForObject("select set_config('crm.request',gen_random_uuid()::text,true)",String.class);
            db.update("update tasks set assignee_id=?::uuid,version=version+1 where id=?::uuid",target,late);
        })).rootCause().hasMessageContaining("Task assignment denied");
    }

    @ParameterizedTest @EnumSource(value=Role.class,names="OWNER",mode=EnumSource.Mode.EXCLUDE)
    void everyRoleSeesOnlyWhatItsAccessAllows(Role role) throws Exception {
        var user=join("subject",role); var peer=join("peer",Role.REP);
        if(role==Role.MANAGER) send(owner,post(root+"/teams"),"{\"name\":\"Team\",\"memberIds\":[\"%s\",\"%s\"]}".formatted(member(user),member(peer))).andExpect(status().isCreated());
        boolean sales=role.canAccessLeads();
        var records=new LinkedHashMap<String,String>();
        if(sales) records.put("own",lead(user,"Matrix own","own@harbour.test",false));
        records.put("hidden",lead(owner,"Matrix hidden","hidden@harbour.test",false));
        records.put("unassigned",lead(owner,"Matrix unassigned","free@harbour.test",true));
        records.put("team",lead(peer,"Matrix team","team@harbour.test",false));
        records.put("shared",lead(owner,"Matrix shared","shared@harbour.test",false));
        records.put("archived",lead(owner,"Matrix archived","old@harbour.test",false));
        if(sales) for(String name:new String[]{"shared","archived"})
            send(owner,put(root+"/access/leads/"+records.get(name)),"{\"ownerId\":\"%s\",\"version\":1,\"memberIds\":[\"%s\"]}".formatted(member(owner),member(user))).andExpect(status().isOk());
        for(var entry:records.entrySet()) note(owner,"leads",entry.getValue(),"Note "+entry.getKey()).andExpect(status().isCreated());
        long version=((Number)value(read(owner,"/leads/"+records.get("archived")),"$.version")).longValue();
        send(owner,post(root+"/leads/"+records.get("archived")+"/archive"),"{\"version\":"+version+"}").andExpect(status().isOk());

        var visible=switch(role) {
            case ADMIN -> records.keySet();
            case MANAGER -> Set.of("own","team","shared","archived");
            case REP -> Set.of("own","shared","archived");
            default -> Set.<String>of();
        };
        for(var entry:records.entrySet()) {
            String path="/activities/leads/"+entry.getValue();
            var expected=!sales?status().isForbidden():visible.contains(entry.getKey())?status().isOk():status().isNotFound();
            read(user,path).andExpect(expected);
            note(user,"leads",entry.getValue(),"Attempt").andExpect(visible.contains(entry.getKey())?status().isCreated():expected);
            send(user,post(root+"/tasks"),task("Attempt",today(),",\"kind\":\"leads\",\"recordId\":\"%s\"".formatted(entry.getValue())))
                .andExpect(visible.contains(entry.getKey())?status().isCreated():expected);
        }
        var search=send(user,post(root+"/search"),"{\"text\":\"matrix\",\"kind\":\"leads\"}");
        if(!sales) { search.andExpect(status().isForbidden()); read(user,"/tasks").andExpect(status().isForbidden()); return; }
        int active=visible.size()-1;
        search.andExpect(jsonPath("$[0].total").value(active)).andExpect(jsonPath("$[0].hits.length()").value(active));
        send(user,post(root+"/search"),"{\"text\":\"MATRIX\",\"kind\":\"leads\",\"archived\":true}").andExpect(jsonPath("$[0].total").value(visible.size()));
        send(user,post(root+"/search"),"{\"text\":\"hidden@harbour\"}").andExpect(jsonPath("$[0].total").value(role==Role.ADMIN?1:0));

        workspaces.revoke(owner,tenant,UUID.fromString(member(user)),randomUUID());
        for(String path:new String[]{"/tasks","/activities/leads/"+records.get("own"),"/leads"}) read(user,path).andExpect(status().isNotFound());
        send(user,post(root+"/search"),"{\"text\":\"matrix\"}").andExpect(status().isNotFound());
        // Work left by someone who has gone stays visible to administrators, who can reassign it.
        read(owner,"/tasks?owner=ALL").andExpect(jsonPath("$[0].assignee").value(user.email()));
        String id=value(read(owner,"/tasks?owner=ALL"),"$[0].id");
        send(owner,put(root+"/tasks/"+id),"{\"version\":1,\"title\":\"Taken over\",\"type\":\"CALL\",\"priority\":\"LOW\",\"dueDate\":\"%s\",\"assigneeId\":\"%s\"}"
            .formatted(today(),member(owner))).andExpect(jsonPath("$.assignee").value(owner.email()));
    }

    @Test void searchMatchesEveryKindLiterallyAndOtherWorkspacesStayInvisible() throws Exception {
        String account=value(send(owner,post(root+"/accounts"),"{\"name\":\"Quay 100% Ltd\",\"domain\":\"quay.test\"}"),"$.id");
        String contact=contact(owner,"Quinn Quay","quinn@quay.test",account);
        send(owner,post(root+"/deals"),"{\"title\":\"Quay booking app\",\"accountId\":\"%s\",\"contactId\":\"%s\",\"pipelineId\":\"%s\"}"
            .formatted(account,contact,JsonPath.<String>read(read(owner,"/pipelines").andReturn().getResponse().getContentAsString(),"$[0].id"))).andExpect(status().isCreated());
        send(owner,post(root+"/search"),"{\"text\":\"quay\"}").andExpect(jsonPath("$[*].kind",contains("leads","contacts","accounts","deals")))
            .andExpect(jsonPath("$[*].total",contains(0,1,1,1)));
        send(owner,post(root+"/search"),"{\"text\":\"100%\"}").andExpect(jsonPath("$[*].total",contains(0,0,1,0)));
        send(owner,post(root+"/search"),"{\"text\":\"%%\"}").andExpect(jsonPath("$[*].total",contains(0,0,0,0)));
        for(String invalid:new String[]{"{}","{\"text\":\"q\"}","{\"text\":\"quay\",\"kind\":\"members\"}","{\"text\":\""+"q".repeat(101)+"\"}"})
            send(owner,post(root+"/search"),invalid).andExpect(status().isBadRequest());
        var stranger=principal("stranger");
        UUID outside=workspaces.create(stranger,"Outside",randomUUID(),randomUUID());
        send(stranger,post("/v1/workspaces/"+outside+"/search"),"{\"text\":\"quay\"}").andExpect(jsonPath("$[*].total",contains(0,0,0,0)));
        send(stranger,post(root+"/search"),"{\"text\":\"quay\"}").andExpect(status().isNotFound());
        for(String kind:new String[]{"contacts","leads"})
            send(stranger,get("/v1/workspaces/"+outside+"/activities/"+kind+"/"+contact),"").andExpect(status().isNotFound());
    }

    @Test void contactDuplicatesExplainMatchesAndHideOtherPeoplesRecords() throws Exception {
        var rep=join("rep",Role.REP);
        String account=value(send(rep,post(root+"/accounts"),"{\"name\":\"Harbour Studio\"}"),"$.id");
        String mine=contact(rep,"Samira Khan","Sam@Harbour.test",account);
        contact(rep,"Samirah Khan","other@harbour.test",account);
        lead(rep,"Company lead","",false);
        lead(rep,"Email lead","sam@harbour.test",false);
        contact(owner,"Hidden twin","sam@harbour.test",null);
        read(rep,"/contacts/"+mine+"/candidates").andExpect(status().isOk())
            .andExpect(jsonPath("$[*].reason",contains("SAME_EMAIL","SAME_COMPANY","SIMILAR_NAME")))
            .andExpect(jsonPath("$[*].name",contains("Email lead","Company lead","Samirah Khan")));
        read(owner,"/contacts/"+mine+"/candidates").andExpect(jsonPath("$[*].name",hasItem("Hidden twin")));
        read(rep,"/contacts/"+mine).andExpect(jsonPath("$.email").value("Sam@Harbour.test")).andExpect(jsonPath("$.version").value(1));
        read(join("reader",Role.READ_ONLY),"/contacts/"+mine+"/candidates").andExpect(status().isForbidden());
        read(join("other",Role.REP),"/contacts/"+mine+"/candidates").andExpect(status().isNotFound());
    }

    @Test void cursorsAreStableAndBoundToPersonWorkspaceListAndFilters() throws Exception {
        var admin=join("admin",Role.ADMIN);
        var ids=new ArrayList<String>();
        for(int i=0;i<5;i++) ids.addFirst(lead(owner,"Page "+i,"p"+i+"@harbour.test",false));
        var first=read(owner,"/leads?limit=2");
        String next=first.andReturn().getResponse().getHeader(Cursors.HEADER);
        assertThat(JsonPath.<List<String>>read(first.andReturn().getResponse().getContentAsString(),"$[*].id")).isEqualTo(ids.subList(0,2));
        // The row that ended the page is archived and a new one arrives. Nothing is skipped or repeated.
        send(owner,post(root+"/leads/"+ids.get(1)+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        lead(owner,"Newest","new@harbour.test",false);
        read(owner,"/leads?limit=2&after="+next).andExpect(jsonPath("$[*].id",contains(ids.get(2),ids.get(3))));
        char flipped=next.charAt(10)=='A'?'B':'A';
        for(String forged:new String[]{ids.get(0),next.substring(0,79),next.substring(0,10)+flipped+next.substring(11),"%20","A".repeat(80)})
            read(owner,"/leads?limit=2&after="+forged).andExpect(status().isBadRequest());
        read(admin,"/leads?limit=2&after="+next).andExpect(status().isBadRequest());
        read(owner,"/leads?limit=2&state=ALL&after="+next).andExpect(status().isBadRequest());
        read(owner,"/contacts?limit=2&after="+next).andExpect(status().isBadRequest());
        UUID other=workspaces.create(owner,"Second",randomUUID(),randomUUID());
        send(owner,get("/v1/workspaces/"+other+"/leads?after="+next),"").andExpect(status().isBadRequest());
        for(int i=0;i<4;i++) send(owner,post(root+"/tasks"),task("Same day "+i,today(),"")).andExpect(status().isCreated());
        var seen=new HashSet<String>();
        String cursor="";
        do {
            var page=read(owner,"/tasks?limit=3"+cursor);
            seen.addAll(JsonPath.<List<String>>read(page.andReturn().getResponse().getContentAsString(),"$[*].id"));
            String token=page.andReturn().getResponse().getHeader(Cursors.HEADER);
            cursor=token==null?null:"&after="+token;
        } while(cursor!=null);
        assertThat(seen).hasSize(4);
        for(String path:new String[]{"/tasks","/activities/leads/"+ids.get(0),"/leads","/contacts","/accounts","/deals"})
            for(String size:new String[]{"0","101"}) read(owner,path+"?limit="+size).andExpect(status().isBadRequest());
    }
}
