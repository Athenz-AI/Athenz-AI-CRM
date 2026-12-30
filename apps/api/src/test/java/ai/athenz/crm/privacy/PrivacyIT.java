package ai.athenz.crm.privacy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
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

/** Erasure, retention, closure, export, limits and the dashboard. */
@SpringBootTest
class PrivacyIT {
    private static final String EMAIL="asha.rao@person.test",PHONE="+919800000001",NAME="Asha Rao";
    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired PrivacyService privacy;
    @Autowired JdbcClient db;
    @Autowired TransactionTemplate tx;
    private final Principal owner=principal("owner");
    private MockMvc mvc;
    private UUID tenant;
    private String root;

    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant=workspaces.create(owner,"Private studio",randomUUID(),randomUUID());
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
    private static <T> T value(ResultActions result,String path) throws Exception { return JsonPath.read(result.andReturn().getResponse().getContentAsString(),path); }
    private Principal join(String label,Role role) {
        var user=principal(label);
        workspaces.invite(owner,tenant,user.email(),role,randomUUID(),randomUUID());
        workspaces.accept(user,tenant,randomUUID(),randomUUID());
        return user;
    }
    private String lead(Principal user,String name,String email,String phone) throws Exception {
        return value(send(user,post(root+"/leads"),"{\"name\":\"%s\",\"company\":\"Rao Design\",\"email\":\"%s\",\"phone\":\"%s\",\"source\":\"EVENT\",\"channel\":\"OTHER\",\"provenance\":\"Met %s\",\"permissionBasis\":\"UNKNOWN\"}"
            .formatted(name,email,phone,name)).andExpect(status().isCreated()),"$.id");
    }
    private JsonPathId convert(String lead) throws Exception {
        String pipelines=read(owner,"/pipelines").andReturn().getResponse().getContentAsString();
        send(owner,post(root+"/leads/"+lead+"/qualification"),"{\"version\":1}").andExpect(status().isOk());
        var result=send(owner,post(root+"/leads/"+lead+"/conversion"),"{\"version\":2,\"pipelineId\":\"%s\",\"dealTitle\":\"Site\"}".formatted(JsonPath.<String>read(pipelines,"$[0].id"))).andExpect(status().isCreated());
        return new JsonPathId(value(result,"$.contactId"),value(result,"$.dealId"),pipelines);
    }
    private record JsonPathId(String contact,String deal,String pipelines) {}
    /** The migration role with this workspace's context, for time travel and for looking at every table. */
    private <T> T admin(SqlWork<T> work) throws Exception {
        try(var c=DriverManager.getConnection(System.getenv("DB_URL"),"crm_migrator",System.getenv("MIGRATION_PASSWORD"));var s=c.createStatement()) {
            s.execute("select set_config('crm.tenant','"+tenant+"',false)");
            return work.run(s);
        }
    }
    private interface SqlWork<T> { T run(Statement statement) throws Exception; }
    private long number(String sql) throws Exception { return admin(s->{ var r=s.executeQuery(sql); r.next(); return r.getLong(1); }); }
    private List<String> tenantTables() throws Exception {
        return admin(s->{
            var names=new ArrayList<String>();
            var r=s.executeQuery("select c.relname from pg_class c join pg_attribute a on a.attrelid=c.oid and a.attname='tenant_id' where c.relkind='r' and c.relnamespace='public'::regnamespace order by 1");
            while(r.next()) names.add(r.getString(1));
            return names;
        });
    }
    private String everything() throws Exception {
        var text=new StringBuilder();
        for(String table:tenantTables()) text.append(this.<String>admin(s->{ var r=s.executeQuery("select coalesce(string_agg(t::text,E'\\n'),'') from "+table+" t where tenant_id='"+tenant+"'"); r.next(); return table+"\n"+r.getString(1)+"\n"; }));
        return text.toString();
    }

    @Test void erasureRemovesThePersonEverywhereAndKeepsTheOptOut() throws Exception {
        String field=value(send(owner,post(root+"/fields/leads"),"{\"name\":\"Note\",\"type\":\"TEXT\",\"required\":false,\"options\":[]}"),"$.id");
        String twin=lead(owner,"Asha R","asha.old@person.test","");
        String lead=value(send(owner,post(root+"/leads"),"{\"name\":\"%s\",\"company\":\"Rao Design\",\"email\":\"Asha.Rao@Person.test\",\"phone\":\"%s\",\"source\":\"EVENT\",\"channel\":\"OTHER\",\"provenance\":\"Met Asha Rao\",\"permissionBasis\":\"UNKNOWN\",\"customFields\":[{\"fieldId\":\"%s\",\"version\":1,\"value\":\"Asha Rao likes blue\"}]}"
            .formatted(NAME,PHONE,field)),"$.id");
        send(owner,post(root+"/leads/"+twin+"/merge"),"{\"survivorId\":\"%s\",\"confirmation\":\"MERGE\"}".formatted(lead)).andExpect(status().isOk());
        var ids=convert(lead);
        for(String target:new String[]{"leads/"+lead,"contacts/"+ids.contact,"deals/"+ids.deal}) {
            String[] parts=target.split("/");
            send(owner,post(root+"/activities/"+target),"{\"type\":\"NOTE\",\"subject\":\"Asha Rao called\",\"body\":\"asha.rao@person.test\",\"occurredAt\":\"2026-01-01T00:00:00Z\"}").andExpect(status().isCreated());
            send(owner,post(root+"/tasks"),"{\"title\":\"Call Asha Rao\",\"details\":\"%s\",\"type\":\"CALL\",\"priority\":\"LOW\",\"dueDate\":\"2026-12-31\",\"kind\":\"%s\",\"recordId\":\"%s\"}".formatted(PHONE,parts[0],parts[1])).andExpect(status().isCreated());
        }
        send(owner,post(root+"/outreach/contacts/"+ids.contact+"/opt-out"),"{\"channel\":\"EMAIL\",\"reason\":\"Asha Rao asked\"}").andExpect(status().isOk());
        mvc.perform(post(root+"/imports").with(oidcLogin().idToken(t->t.issuer(owner.issuer()).subject(owner.subject()).claim("email",owner.email()).claim("email_verified",true)))
            .with(csrf()).header("Idempotency-Key",randomUUID()).header("X-File-Name","list.csv").contentType("text/csv").content("Name,Email\nAsha Rao,ASHA.RAO@person.test\nOther Person,other@person.test")).andExpect(status().isCreated());
        String bystander=lead(owner,"Other Lead","other@person.test","");

        var rep=join("rep",Role.REP);
        String path=root+"/erasures/contacts/"+ids.contact;
        send(rep,post(path),"{\"confirmation\":\"ERASE\"}").andExpect(status().isForbidden());
        send(owner,post(path),"{\"confirmation\":\"yes\"}").andExpect(status().isBadRequest());
        send(owner,post(root+"/erasures/accounts/"+ids.contact),"{\"confirmation\":\"ERASE\"}").andExpect(status().isNotFound());
        assertThat(everything()).containsIgnoringCase("asha");
        send(owner,post(path),"{\"confirmation\":\"ERASE\"}").andExpect(status().isNoContent());

        assertThat(everything()).doesNotContainIgnoringCase("asha").doesNotContain("9800000001").contains("other@person.test","Other Person");
        read(owner,"/contacts/"+ids.contact).andExpect(jsonPath("$.name").value("Erased person")).andExpect(jsonPath("$.archivedAt").isString()).andExpect(jsonPath("$.optedOut").value(true));
        read(owner,"/leads/"+bystander).andExpect(jsonPath("$.name").value("Other Lead"));
        read(owner,"/deals/"+ids.deal).andExpect(jsonPath("$.title").value("Site"));
        send(owner,post(path),"{\"confirmation\":\"ERASE\"}").andExpect(status().isConflict());
        // The opt-out still works for the same address and number, and can still be lifted.
        String back=lead(owner,"New entry",EMAIL,"");
        read(owner,"/leads/"+back).andExpect(jsonPath("$.optedOut").value(true));
        read(owner,"/leads/"+lead(owner,"New entry 2","",PHONE)).andExpect(jsonPath("$.optedOut").value(true));
        read(owner,"/audit?area=data").andExpect(jsonPath("$[0].operation").value("person.erased")).andExpect(jsonPath("$[0].detail").value("request"));
        assertThatThrownBy(()->tx.executeWithoutResult(s->{ workspaces.scopeWorkspace(rep,tenant,true); db.sql("select erase_person('leads',?::uuid)").param(bystander).query(Boolean.class).single(); }))
            .rootCause().hasMessageContaining("Erasure denied");
        for(String denied:new String[]{"select erase_records('leads','"+bystander+"','REQUEST')","update leads set erased_at=now()","update workspaces set member_limit=999","select purge_workspace('"+tenant+"',now())"})
            assertThatThrownBy(()->tx.executeWithoutResult(s->{ workspaces.scopeWorkspace(owner,tenant,true); db.sql(denied).query().listOfRows(); })).rootCause().hasMessageContaining("permission denied");
    }

    @Test void liftedOptOutWorksAfterErasure() throws Exception {
        String lead=lead(owner,NAME,EMAIL,"");
        send(owner,post(root+"/outreach/leads/"+lead+"/opt-out"),"{\"channel\":\"EMAIL\",\"reason\":\"Asked\"}").andExpect(status().isOk());
        send(owner,post(root+"/erasures/leads/"+lead),"{\"confirmation\":\"ERASE\"}").andExpect(status().isNoContent());
        String back=lead(owner,"Returned",EMAIL,"");
        send(owner,post(root+"/outreach/leads/"+back+"/restore"),"{\"reason\":\"New contract\",\"evidence\":\"Signed form 1\"}").andExpect(status().isOk()).andExpect(jsonPath("$.optedOut").value(false));
    }

    @Test void retentionErasesOnlyLongArchivedPeopleWithNothingActive() throws Exception {
        String old=lead(owner,"Old Person","old@person.test",""),recent=lead(owner,"Recent Person","recent@person.test",""),active=lead(owner,"Active Person","active@person.test","");
        String linked=lead(owner,"Linked Person","linked@person.test","");
        convert(linked);
        long version=((Number)value(read(owner,"/leads/"+linked),"$.version")).longValue();
        send(owner,post(root+"/leads/"+linked+"/archive"),"{\"version\":"+version+"}").andExpect(status().isOk());
        for(String id:new String[]{old,recent}) send(owner,post(root+"/leads/"+id+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        admin(s->{
            s.execute("begin"); s.execute("alter table leads disable trigger user");
            s.executeUpdate("update leads set archived_at=now()-interval '25 months' where id in ('"+old+"','"+linked+"')");
            s.executeUpdate("update leads set archived_at=now()-interval '23 months' where id='"+recent+"'");
            s.execute("alter table leads enable trigger user"); s.execute("commit"); return null;
        });
        assertThat(privacy.work()).isZero();
        var admin=join("admin",Role.ADMIN);
        send(admin,put(root+"/retention"),"{\"version\":1,\"months\":24}").andExpect(status().isForbidden());
        send(owner,put(root+"/retention"),"{\"version\":1,\"months\":0}").andExpect(status().isBadRequest());
        send(owner,put(root+"/retention"),"{\"version\":1,\"months\":24}").andExpect(jsonPath("$.retentionMonths").value(24));
        send(owner,put(root+"/retention"),"{\"version\":1,\"months\":12}").andExpect(status().isConflict());
        assertThat(privacy.work()).isEqualTo(1);
        read(owner,"/leads/"+old).andExpect(jsonPath("$.name").value("Erased person"));
        for(var kept:Map.of(recent,"Recent Person",active,"Active Person",linked,"Linked Person").entrySet()) read(owner,"/leads/"+kept.getKey()).andExpect(jsonPath("$.name").value(kept.getValue()));
        send(owner,put(root+"/retention"),"{\"version\":2,\"months\":null}").andExpect(jsonPath("$.retentionMonths").isEmpty());
        read(owner,"/audit?area=settings").andExpect(jsonPath("$[0].operation").value("workspace.retention")).andExpect(jsonPath("$[0].detail").value("24 months → off"));
    }

    @Test void closureWaitsThirtyDaysThenRemovesEveryRowOfThatWorkspaceOnly() throws Exception {
        String lead=lead(owner,NAME,EMAIL,PHONE);
        var ids=convert(lead);
        var admin=join("admin",Role.ADMIN);
        send(owner,post(root+"/teams"),"{\"name\":\"Field\",\"memberIds\":[\"%s\"]}".formatted(JsonPath.<String>read(read(owner,"/members?q="+admin.email()).andReturn().getResponse().getContentAsString(),"$[0].id"))).andExpect(status().isCreated());
        send(owner,post(root+"/activities/deals/"+ids.deal),"{\"type\":\"NOTE\",\"subject\":\"x\",\"occurredAt\":\"2026-01-01T00:00:00Z\"}").andExpect(status().isCreated());
        send(owner,post(root+"/exports/leads"),"{\"state\":\"ALL\"}").andExpect(status().isOk());
        UUID neighbour=workspaces.create(owner,"Neighbour",randomUUID(),randomUUID());
        send(owner,post("/v1/workspaces/"+neighbour+"/leads"),"{\"name\":\"Stays\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"UNKNOWN\"}").andExpect(status().isCreated());

        send(admin,post(root+"/closure"),"{\"version\":1,\"confirmation\":\"Private studio\"}").andExpect(status().isForbidden());
        send(owner,post(root+"/closure"),"{\"version\":1,\"confirmation\":\"private\"}").andExpect(status().isBadRequest());
        send(owner,post(root+"/closure"),"{\"version\":1,\"confirmation\":\"Private studio\"}").andExpect(jsonPath("$.closesAt").isString());
        send(owner,post(root+"/closure"),"{\"version\":2,\"confirmation\":\"Private studio\"}").andExpect(status().isConflict());
        assertThat(privacy.work()).isZero();
        send(owner,post(root+"/closure/cancel"),"{\"version\":2}").andExpect(jsonPath("$.closesAt").isEmpty());
        send(owner,post(root+"/closure"),"{\"version\":3,\"confirmation\":\"Private studio\"}").andExpect(status().isOk());
        assertThatThrownBy(()->tx.executeWithoutResult(s->{ workspaces.scopeWorkspace(owner,tenant,true);
            db.sql("update workspaces set closes_at=now(),version=version+1 where tenant_id=?").param(tenant).update(); })).rootCause().hasMessageContaining("Closure needs thirty days");
        admin(s->{ s.execute("begin"); s.execute("alter table workspaces disable trigger user"); s.execute("create policy travel on workspaces for update to crm_migrator using (tenant_id=workspace_id())");
            s.executeUpdate("update workspaces set closes_at=now()-interval '1 minute' where tenant_id='"+tenant+"'");
            s.execute("drop policy travel on workspaces"); s.execute("alter table workspaces enable trigger user"); s.execute("commit"); return null; });
        assertThat(privacy.work()).isEqualTo(1);
        for(String table:tenantTables()) if(!table.equals("closed_workspaces")) assertThat(number("select count(*) from "+table+" where tenant_id='"+tenant+"'")).as(table).isZero();
        assertThat(number("select row_count from closed_workspaces where tenant_id='"+tenant+"'")).isGreaterThan(20);
        read(owner,"/leads").andExpect(status().isNotFound());
        send(owner,get("/v1/workspaces/"+neighbour+"/leads"),"").andExpect(jsonPath("$[0].name").value("Stays"));
    }

    @Test void closureListCoversEveryTenantTable() throws Exception {
        var listed=admin(s->{ var r=s.executeQuery("select unnest(workspace_tables())"); var names=new ArrayList<String>(); while(r.next()) names.add(r.getString(1)); return names; });
        var expected=new ArrayList<>(tenantTables());
        expected.remove("closed_workspaces");
        assertThat(listed).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test void onlyTheOwnerExportsEverythingAndTheArchiveIsComplete() throws Exception {
        String lead=lead(owner,NAME,EMAIL,PHONE);
        convert(lead);
        var rep=join("rep",Role.REP); var admin=join("admin",Role.ADMIN);
        lead(rep,"Rep lead","rep@person.test","");
        for(var user:List.of(rep,admin)) send(user,post(root+"/archive"),"").andExpect(status().isForbidden());
        byte[] zip=send(owner,post(root+"/archive"),"").andExpect(status().isOk()).andExpect(content().contentType("application/zip")).andReturn().getResponse().getContentAsByteArray();
        var files=new HashMap<String,String>();
        try(var in=new ZipInputStream(new ByteArrayInputStream(zip))) { for(var e=in.getNextEntry();e!=null;e=in.getNextEntry()) files.put(e.getName(),new String(in.readAllBytes(),StandardCharsets.UTF_8)); }
        assertThat(files.get("leads.jsonl").lines()).hasSize(2);
        assertThat(files.get("leads.jsonl")).contains(EMAIL,"Rep lead");
        assertThat(files.get("contacts.jsonl")).contains(NAME);
        assertThat(files.get("audit.jsonl")).contains("lead.converted").doesNotContain(EMAIL);
        assertThat(files.get("README.txt")).contains("Not included");
        assertThat(String.join("",files.values())).doesNotContain("fingerprint","request_key","tenant_id");
        read(owner,"/audit?area=data").andExpect(jsonPath("$[0].kind").value("workspace"));
        assertThat(files.keySet()).containsAll(List.of("workspace.json","deals.jsonl","activities.jsonl","tasks.jsonl","custom_values.jsonl","outreach_events.jsonl"));
    }

    @Test void limitsStopNewRecordsMembersAndImportsWithAClearAnswer() throws Exception {
        admin(s->{ s.execute("begin"); s.execute("alter table workspaces disable trigger user"); s.execute("create policy travel on workspaces for update to crm_migrator using (tenant_id=workspace_id())");
            s.executeUpdate("update workspaces set record_limit=2,member_limit=2 where tenant_id='"+tenant+"'");
            s.execute("drop policy travel on workspaces"); s.execute("alter table workspaces enable trigger user"); s.execute("commit"); return null; });
        lead(owner,"One","",""); send(owner,post(root+"/accounts"),"{\"name\":\"Two\"}").andExpect(status().isCreated());
        send(owner,post(root+"/leads"),"{\"name\":\"Three\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"UNKNOWN\"}")
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIMIT_REACHED")).andExpect(jsonPath("$.request_id").isString());
        send(owner,post(root+"/members"),"{\"email\":\"a@example.test\",\"role\":\"REP\"}").andExpect(status().isOk());
        send(owner,post(root+"/members"),"{\"email\":\"b@example.test\",\"role\":\"REP\"}").andExpect(jsonPath("$.code").value("LIMIT_REACHED"));
        read(owner,"/usage").andExpect(jsonPath("$.records").value(2)).andExpect(jsonPath("$.recordLimit").value(2)).andExpect(jsonPath("$.members").value(2));
        read(owner,"/leads").andExpect(jsonPath("$.length()").value(1));
    }

    @Test void dashboardReconcilesVisibleRecordsByDateAndCurrency() throws Exception {
        var ids=convert(lead(owner,NAME,EMAIL,""));
        String second=convert(lead(owner,"Second","second@person.test","")).deal,third=convert(lead(owner,"Third","third@person.test","")).deal,fourth=convert(lead(owner,"Fourth","fourth@person.test","")).deal;
        lead(owner,"Plain","","");
        String won=JsonPath.read(ids.pipelines,"$[0].stages[6].id"),lost=JsonPath.read(ids.pipelines,"$[0].stages[7].id");
        var today=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String close="{\"version\":1,\"stageId\":\"%s\",\"amount\":\"%s\",\"currency\":\"%s\",\"closeDate\":\"%s\"}";
        send(owner,patch(root+"/deals/"+ids.deal),close.formatted(won,"100.10","INR",today)).andExpect(status().isOk());
        send(owner,patch(root+"/deals/"+second),close.formatted(won,"0.20","USD",today.minusDays(29))).andExpect(status().isOk());
        send(owner,patch(root+"/deals/"+third),"{\"version\":1,\"stageId\":\"%s\",\"lostReason\":\"Budget\"}".formatted(lost)).andExpect(status().isOk());
        send(owner,post(root+"/tasks"),"{\"title\":\"Late\",\"type\":\"TODO\",\"priority\":\"LOW\",\"dueDate\":\"%s\"}".formatted(today.minusDays(1))).andExpect(status().isCreated());
        admin(s->{ s.execute("begin"); for(String t:new String[]{"deals","deal_stage_history"}) { s.execute("alter table "+t+" disable trigger user"); s.execute("create policy travel on "+t+" for update to crm_migrator using (tenant_id=workspace_id())"); }
            s.executeUpdate("update deals set created_at=now()-interval '20 days' where id='"+fourth+"'"); s.executeUpdate("update deal_stage_history set created_at=now()-interval '20 days' where deal_id='"+fourth+"'");
            for(String t:new String[]{"deals","deal_stage_history"}) { s.execute("drop policy travel on "+t); s.execute("alter table "+t+" enable trigger user"); } s.execute("commit"); return null; });
        read(owner,"/dashboard").andExpect(status().isOk())
            .andExpect(jsonPath("$.won[*].currency",contains("INR","USD"))).andExpect(jsonPath("$.won[*].amount",contains("100.1","0.2")))
            .andExpect(jsonPath("$.wonDeals").value(2)).andExpect(jsonPath("$.lostDeals").value(1)).andExpect(jsonPath("$.overdueTasks").value(1))
            .andExpect(jsonPath("$.open[0].deals").value(1)).andExpect(jsonPath("$.open.length()").value(6))
            .andExpect(jsonPath("$.sources[0].source").value("EVENT")).andExpect(jsonPath("$.sources[0].leads").value(5)).andExpect(jsonPath("$.sources[0].converted").value(4))
            .andExpect(jsonPath("$.staleDeals").value(1)).andExpect(jsonPath("$.stale[0].id").value(fourth));
        send(owner,post(root+"/activities/deals/"+fourth),"{\"type\":\"CALL\",\"subject\":\"Checked in\",\"occurredAt\":\"%s\"}".formatted(OffsetDateTime.now().minusHours(1))).andExpect(status().isCreated());
        read(owner,"/dashboard?days=90").andExpect(jsonPath("$.staleDeals").value(0));
        var rep=join("rep",Role.REP);
        read(rep,"/dashboard").andExpect(jsonPath("$.wonDeals").value(0)).andExpect(jsonPath("$.won",empty())).andExpect(jsonPath("$.sources",empty())).andExpect(jsonPath("$.overdueTasks").value(0)).andExpect(jsonPath("$.open[0].deals").value(0));
        read(join("reader",Role.READ_ONLY),"/dashboard").andExpect(status().isForbidden());
        read(owner,"/dashboard?days=31").andExpect(status().isBadRequest());
        read(principal("stranger"),"/dashboard").andExpect(status().isNotFound());
    }
}
