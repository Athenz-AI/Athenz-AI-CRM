package ai.athenz.crm.leads;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

/** CSV import, export and the audit view. */
@SpringBootTest
class ImportIT {
    private static final String MAP="{\"version\":%d,\"columns\":{\"name\":0,\"email\":1,\"phone\":2%s},\"source\":\"EVENT\",\"channel\":\"IN_PERSON\",\"permissionBasis\":\"UNKNOWN\",\"provenance\":\"Trade fair\"}";
    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired ImportService imports;
    @Autowired JdbcClient db;
    @Autowired TransactionTemplate tx;
    private final Principal owner=principal("owner");
    private MockMvc mvc;
    private UUID tenant;
    private String root;

    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        while(tx.execute(s->db.sql("select stop_import(tenant_id,id,lease_token) from claim_import(3600)").query(Boolean.class).optional()).isPresent());
        tenant=workspaces.create(owner,"Imports",randomUUID(),randomUUID());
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
    private ResultActions upload(Principal user,byte[] file) throws Exception {
        return mvc.perform(post(root+"/imports").with(oidcLogin().idToken(t->t.issuer(user.issuer()).subject(user.subject()).claim("email",user.email())
            .claim("email_verified",true))).with(csrf()).header("Idempotency-Key",randomUUID()).header("X-File-Name","fair%20list.csv").contentType("text/csv").content(file));
    }
    private String uploaded(Principal user,String csv) throws Exception {
        return value(upload(user,csv.getBytes(StandardCharsets.UTF_8)).andExpect(status().isCreated()),"$.id");
    }
    private ResultActions check(Principal user,String id,long version,String extra) throws Exception {
        return send(user,post(root+"/imports/"+id+"/check"),MAP.formatted(version,extra));
    }
    private Principal join(String label,Role role) {
        var user=principal(label);
        workspaces.invite(owner,tenant,user.email(),role,randomUUID(),randomUUID());
        workspaces.accept(user,tenant,randomUUID(),randomUUID());
        return user;
    }
    private int leads(Principal user) {
        return tx.execute(s->{ workspaces.scopeWorkspace(user,tenant,false); return db.sql("select count(*) from leads").query(Integer.class).single(); });
    }

    @Test void checkReportsEveryRowAndWritesNothing() throws Exception {
        send(owner,post(root+"/leads"),"{\"name\":\"Known\",\"email\":\"known@fair.test\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"DO_NOT_CONTACT\"}").andExpect(status().isCreated());
        String field=value(send(owner,post(root+"/fields/leads"),"{\"name\":\"Budget\",\"type\":\"NUMBER\",\"required\":false,\"options\":[]}"),"$.id");
        String id=uploaded(owner,"\ufeffFull name,Email,Phone,Budget\r\n\"Rao, Asha\",asha@fair.test,'+919800000001,250\r\nBad mail,nope,,\r\n,none@fair.test,,\r\n"+
            "Twice,ASHA@fair.test,,\r\nExisting,Known@fair.test,,\r\nBad number,n@fair.test,,lots\r\n\r\nShort row\r\nMulti,\"m@fair.test\",,\"1\"\r\n");
        read(owner,"/imports/"+id).andExpect(jsonPath("$.total").value(8)).andExpect(jsonPath("$.status").value("UPLOADED")).andExpect(jsonPath("$.fileName").value("fair list.csv"))
            .andExpect(jsonPath("$.headers[0]").value("Full name"));
        check(owner,id,1,",\""+field+"\":3").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CHECKED")).andExpect(jsonPath("$.valid").value(3))
            .andExpect(jsonPath("$.invalid").value(3)).andExpect(jsonPath("$.duplicates").value(2)).andExpect(jsonPath("$.optedOut").value(1));
        assertThat(leads(owner)).isEqualTo(1);
        read(owner,"/imports/"+id+"/rows?state=INVALID").andExpect(jsonPath("$[*].rowNumber",contains(2,3,6))).andExpect(jsonPath("$[*].field",contains("email","name","customFields")));
        String next=read(owner,"/imports/"+id+"/rows?state=INVALID&limit=2").andReturn().getResponse().getHeader(Cursors.HEADER);
        read(owner,"/imports/"+id+"/rows?state=INVALID&limit=2&after="+next).andExpect(jsonPath("$[*].rowNumber",contains(6)));
        read(owner,"/imports/"+id+"/rows?state=DUPLICATE&after="+next).andExpect(status().isBadRequest());
        read(owner,"/imports/"+id+"/rows?state=DUPLICATE").andExpect(jsonPath("$[*].field",contains("file","existing")));

        send(owner,post(root+"/imports/"+id+"/start"),"{\"version\":2,\"skipDuplicates\":true}").andExpect(jsonPath("$.status").value("QUEUED"));
        assertThat(imports.work()).isTrue();
        read(owner,"/imports/"+id).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.imported").value(3)).andExpect(jsonPath("$.rejected").value(0));
        read(owner,"/leads?limit=100").andExpect(jsonPath("$[?(@.name=='Rao, Asha')].phone",contains("+919800000001")))
            .andExpect(jsonPath("$[?(@.name=='Rao, Asha')].provenance",contains("Trade fair (fair list.csv, row 1)"))).andExpect(jsonPath("$[?(@.name=='Rao, Asha')].verification",contains("UNVERIFIED")));
        read(owner,"/audit?area=data").andExpect(jsonPath("$[0].operation").value("import.done")).andExpect(jsonPath("$[0].detail").value("3 of 8 rows"));
    }

    @Test void importedPeopleWhoOptedOutStayBlocked() throws Exception {
        String known=value(send(owner,post(root+"/leads"),"{\"name\":\"Known\",\"email\":\"stop@fair.test\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"UNKNOWN\"}"),"$.id");
        send(owner,post(root+"/outreach/leads/"+known+"/opt-out"),"{\"channel\":\"EMAIL\",\"reason\":\"Asked\"}").andExpect(status().isOk());
        send(owner,post(root+"/leads/"+known+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        String id=uploaded(owner,"Name,Email,Phone\nBack again,STOP@fair.test,\n");
        check(owner,id,1,"").andExpect(jsonPath("$.valid").value(1)).andExpect(jsonPath("$.optedOut").value(1));
        send(owner,post(root+"/imports/"+id+"/start"),"{\"version\":2,\"skipDuplicates\":true}").andExpect(status().isOk());
        imports.work();
        read(owner,"/leads").andExpect(jsonPath("$[0].name").value("Back again")).andExpect(jsonPath("$[0].optedOut").value(true));
    }

    @Test void refusesUnusableFilesAndMappings() throws Exception {
        for(byte[] file:List.of(new byte[0],"Name,Email".getBytes(),"Name\u0000,x\na,b".getBytes(),"N\u00e4me\nx".getBytes(StandardCharsets.ISO_8859_1),
            "Name\nx".getBytes(StandardCharsets.UTF_16),"Name,Email\n\"open,x".getBytes(),"Name,\na,b".getBytes(),("Name\n"+"x\n".repeat(10001)).getBytes(),
            ("Name"+",c".repeat(50)+"\nx").getBytes(),("Name\n"+"x".repeat(2001)).getBytes()))
            upload(owner,file).andExpect(status().isBadRequest());
        upload(owner,new byte[5_242_881]).andExpect(status().is(413));
        String id=uploaded(owner,"Name;Email\nSemi;semi@fair.test\n");
        String good="{\"version\":1,\"columns\":{\"name\":0},\"source\":\"EVENT\",\"channel\":\"OTHER\",\"permissionBasis\":\"UNKNOWN\",\"provenance\":\"x\"}";
        for(String invalid:new String[]{good.replace("\"name\":0",""),good.replace(":0}",":2}"),good.replace(":0}",":-1}"),good.replace("name\":0","name\":0,\"ownerId\":1"),good.replace("EVENT","X"),good.replace("\"x\"","\" \"")})
            send(owner,post(root+"/imports/"+id+"/check"),invalid).andExpect(status().isBadRequest());
        send(owner,post(root+"/imports/"+id+"/start"),"{\"version\":1,\"skipDuplicates\":true}").andExpect(status().isConflict());
        send(owner,post(root+"/imports/"+id+"/check"),good.replace(":1,",":9,")).andExpect(status().isConflict());
        send(owner,post(root+"/imports/"+id+"/check"),good).andExpect(jsonPath("$.valid").value(1));
    }

    @Test void tenThousandRowsSurviveACrashCancellationAndRetryWithoutRepeats() throws Exception {
        var csv=new StringBuilder("Name,Email,Phone\n");
        for(int i=1;i<=10000;i++) csv.append("Person ").append(i).append(',').append(i%100==0?"broken":"p"+i+"@bulk.test").append(",\n");
        long started=System.nanoTime();
        String id=uploaded(owner,csv.toString());
        check(owner,id,1,"").andExpect(jsonPath("$.valid").value(9900)).andExpect(jsonPath("$.invalid").value(100));
        assertThat(System.nanoTime()-started).isLessThan(20_000_000_000L);
        send(owner,post(root+"/imports/"+id+"/start"),"{\"version\":2,\"skipDuplicates\":true}").andExpect(status().isOk());

        // Cancel while the worker is running.
        try(var pool=Executors.newSingleThreadExecutor()) {
            var work=pool.submit(()->imports.work());
            while(leads(owner)<200) Thread.sleep(20);
            send(owner,post(root+"/imports/"+id+"/cancel"),"").andExpect(jsonPath("$.status").value("CANCELLED"));
            work.get(30,TimeUnit.SECONDS);
        }
        int partial=leads(owner);
        assertThat(partial).isBetween(200,9899);
        assertThat(imports.work()).isFalse();
        read(owner,"/imports/"+id).andExpect(jsonPath("$.imported").value(partial));
        send(owner,post(root+"/imports/"+id+"/retry"),"").andExpect(jsonPath("$.status").value("QUEUED"));

        // A worker that died holding the job. Its lease expires and another worker continues, while the dead one is fenced off.
        var dead=tx.execute(s->db.sql("select lease_token from claim_import(1)").query(UUID.class).single());
        assertThat(imports.work()).isFalse();
        Thread.sleep(1100);
        assertThat(imports.work()).isTrue();
        assertThat(tx.<Boolean>execute(s->db.sql("select stop_import(?,?::uuid,?)").param(tenant).param(id).param(dead).query(Boolean.class).single())).isFalse();
        read(owner,"/imports/"+id).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.imported").value(9900));
        assertThat(leads(owner)).isEqualTo(9900);
        assertThat(tx.<Integer>execute(s->{ workspaces.scopeWorkspace(owner,tenant,false);
            return db.sql("select count(distinct email_key) from leads").query(Integer.class).single(); })).isEqualTo(9900);
        send(owner,post(root+"/imports/"+id+"/retry"),"").andExpect(status().isConflict());
        send(owner,post(root+"/imports/"+id+"/cancel"),"").andExpect(status().isConflict());
        System.out.printf("IMPORT 10,000 rows end to end in %.0f s%n",(System.nanoTime()-started)/1e9);
    }

    @Test void revokedUploaderStopsAndFilesStayPrivate() throws Exception {
        var rep=join("rep",Role.REP);
        String id=uploaded(rep,"Name,Email,Phone\nOne,one@fair.test,\nTwo,two@fair.test,\n");
        check(rep,id,1,"").andExpect(status().isOk());
        send(rep,post(root+"/imports/"+id+"/start"),"{\"version\":2,\"skipDuplicates\":true}").andExpect(status().isOk());
        for(String path:new String[]{"/imports/"+id,"/imports/"+id+"/rows?state=VALID"}) read(owner,path).andExpect(status().isNotFound());
        read(owner,"/imports").andExpect(jsonPath("$.length()").value(0));
        workspaces.revoke(owner,tenant,UUID.fromString(value(read(owner,"/members?q="+rep.email()),"$[0].id")),randomUUID());
        assertThat(imports.work()).isTrue();
        assertThat(leads(owner)).isZero();
        read(owner,"/audit?area=data").andExpect(jsonPath("$[0].operation").value("import.failed")).andExpect(jsonPath("$[0].person").value(rep.email()));
    }

    @ParameterizedTest @EnumSource(Role.class)
    void exportFollowsRoleAndVisibilityAndIsAudited(Role role) throws Exception {
        var user=role==Role.OWNER?owner:join("exporter",role);
        send(owner,post(root+"/leads"),"{\"name\":\"=HYPERLINK(1)\",\"company\":\"@cmd \\\"x\\\"\",\"email\":\"\",\"phone\":\"+12025550100\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"Line\\n-2+3\",\"permissionBasis\":\"UNKNOWN\"}").andExpect(status().isCreated());
        var response=send(user,post(root+"/exports/leads"),"{\"state\":\"ACTIVE\"}");
        if(!Set.of(Role.OWNER,Role.ADMIN,Role.MANAGER).contains(role)) { response.andExpect(status().isForbidden()); read(user,"/audit").andExpect(status().isForbidden()); return; }
        String csv=response.andExpect(status().isOk()).andExpect(header().string("Content-Disposition",containsString("athenz-leads.csv"))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\ufeffname,company,email,phone,domain,").doesNotContain("fingerprint","tenant");
        if(role==Role.MANAGER) { assertThat(csv.lines()).hasSize(1); read(user,"/audit").andExpect(status().isForbidden()); }
        else assertThat(csv).contains("\"'=HYPERLINK(1)\",\"'@cmd \"\"x\"\"\",,\"'+12025550100\"").contains(owner.email());
        read(owner,"/audit?area=data").andExpect(jsonPath("$[0].operation").value("export.created")).andExpect(jsonPath("$[0].person").value(user.email()))
            .andExpect(jsonPath("$[0].detail").value(role==Role.MANAGER?"0 rows":"1 rows"));
        for(String kind:new String[]{"contacts","accounts","deals"}) send(user,post(root+"/exports/"+kind),"{\"state\":\"ALL\"}").andExpect(status().isOk());
        send(user,post(root+"/exports/members"),"{\"state\":\"ALL\"}").andExpect(status().isNotFound());
        send(user,post(root+"/exports/leads"),"{}").andExpect(status().isBadRequest());
    }

    @Test void formulaCellsAreDisarmedAndRoundTrip() {
        for(String value:new String[]{"=1+1","+1","-1","@x","\t=1"," =1","\uff1d1"}) assertThat(ai.athenz.crm.audit.CsvProbe.cell(value)).startsWith("\"'");
        assertThat(ai.athenz.crm.audit.CsvProbe.cell("Plain, \"quoted\"")).isEqualTo("\"Plain, \"\"quoted\"\"\"");
        assertThat(ImportService.parse(("h\n"+ai.athenz.crm.audit.CsvProbe.cell("+12025550100")).getBytes(StandardCharsets.UTF_8)).get(1)).containsExactly("+12025550100");
    }

    @Test void auditCoversSalesEventsWithoutValuesAndPagesThem() throws Exception {
        var admin=join("admin",Role.ADMIN);
        String lead=value(send(owner,post(root+"/leads"),"{\"name\":\"Private Name\",\"email\":\"secret@fair.test\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"DO_NOT_CONTACT\"}"),"$.id");
        String other=value(send(owner,post(root+"/leads"),"{\"name\":\"Other\",\"source\":\"OTHER\",\"channel\":\"OTHER\",\"provenance\":\"x\",\"permissionBasis\":\"UNKNOWN\"}"),"$.id");
        send(owner,post(root+"/leads/"+other+"/merge"),"{\"survivorId\":\"%s\",\"confirmation\":\"MERGE\"}".formatted(lead)).andExpect(status().isOk());
        send(owner,patch(root+"/leads/"+lead),"{\"version\":1,\"name\":\"Private Name 2\",\"company\":\"\",\"email\":\"\",\"phone\":\"\",\"domain\":\"\"}").andExpect(status().isOk());
        send(owner,post(root+"/leads/"+lead+"/qualification"),"{\"version\":2}").andExpect(status().isOk());
        String pipelines=read(owner,"/pipelines").andReturn().getResponse().getContentAsString();
        String deal=value(send(owner,post(root+"/leads/"+lead+"/conversion"),"{\"version\":3,\"pipelineId\":\"%s\",\"dealTitle\":\"Quiet deal\"}".formatted(JsonPath.<String>read(pipelines,"$[0].id"))),"$.dealId");
        send(owner,patch(root+"/deals/"+deal),"{\"version\":1,\"stageId\":\"%s\"}".formatted(JsonPath.<String>read(pipelines,"$[0].stages[1].id"))).andExpect(status().isOk());
        send(owner,put(root+"/access/deals/"+deal),"{\"ownerId\":\"%s\",\"version\":2,\"memberIds\":[]}".formatted(JsonPath.<String>read(read(owner,"/members?q="+admin.email()).andReturn().getResponse().getContentAsString(),"$[0].id"))).andExpect(status().isOk());
        send(owner,post(root+"/tasks"),"{\"title\":\"Hidden title\",\"type\":\"TODO\",\"priority\":\"LOW\",\"dueDate\":\"2026-12-31\"}").andExpect(status().isCreated());
        var all=read(admin,"/audit?limit=100").andExpect(status().isOk());
        String text=all.andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(text,"$[*].operation")).contains("workspace.created","member.invited","member.accepted","lead.created","lead.merged","lead.edited",
            "lead.qualified","lead.converted","account.created","contact.created","deal.created","deal.stage.changed","owner.changed","task.created","outreach.opted_out","pipeline.seeded");
        assertThat(JsonPath.<List<String>>read(text,"$[*].id")).allSatisfy(id->assertThat(UUID.fromString(id).version()).isEqualTo(8));
        assertThat(text).doesNotContain("Private Name","secret@fair","Quiet deal","Hidden title");
        var paged=new ArrayList<String>(); String cursor="";
        do {
            var page=read(admin,"/audit?limit=3"+cursor);
            paged.addAll(JsonPath.<List<String>>read(page.andReturn().getResponse().getContentAsString(),"$[*].id"));
            String token=page.andReturn().getResponse().getHeader(Cursors.HEADER);
            cursor=token==null?null:"&after="+token;
        } while(cursor!=null);
        assertThat(paged).doesNotHaveDuplicates().containsExactlyElementsOf(JsonPath.<List<String>>read(text,"$[*].id"));
        read(admin,"/audit?area=tasks").andExpect(jsonPath("$[*].operation",contains("task.created")));
        read(admin,"/audit?area=passwords").andExpect(status().isBadRequest());
        var stranger=principal("stranger");
        UUID outside=workspaces.create(stranger,"Outside",randomUUID(),randomUUID());
        send(stranger,get("/v1/workspaces/"+outside+"/audit"),"").andExpect(jsonPath("$[*].resourceId",not(hasItem(lead))));
        read(stranger,"/audit").andExpect(status().isNotFound());
        assertThat(tx.<Integer>execute(s->{ workspaces.scopeWorkspace(join("rep",Role.REP),tenant,false);
            return db.sql("select count(*) from sales_audit(null,null,100)").query(Integer.class).single(); })).isZero();
    }
}
