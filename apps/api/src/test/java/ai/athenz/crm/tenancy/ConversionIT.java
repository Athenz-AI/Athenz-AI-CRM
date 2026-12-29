package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ConversionIT {
    @Autowired WorkspaceService workspaces;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;

    private static final String LEAD = """
        {"name":"Alex Example","company":"North Studio","domain":"north.example.test","email":"alex@example.test",
         "source":"REFERRAL","channel":"EMAIL","provenance":"Synthetic referral","permissionBasis":"DO_NOT_CONTACT"}
        """;
    private static final String ACCOUNT = "{\"name\":\"Existing studio\"}";
    private static final String CONTACT = """
        {"name":"Existing customer","provenance":"Synthetic meeting","accountId":"%s"}
        """;
    private final Principal owner = principal();
    private MockMvc mvc;
    private UUID tenant;
    private String root;
    private String pipeline;

    @BeforeEach void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant = workspaces.create(owner,"Conversion workspace",randomUUID(),randomUUID());
        root = "/v1/workspaces/"+tenant;
        pipeline = pipelineId(root);
    }

    @Test void concurrentRetriesCreateOneLinkedSetAndPreserveOriginalReceipt() throws Exception {
        UUID receipt = randomUUID();
        String id = created(write(owner,post(root+"/leads").header("Idempotency-Key",receipt),LEAD));
        String lead = root+"/leads/"+id;
        read(owner,lead+"/conversion").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NEW"));
        convert(owner,lead,randomUUID(),draft(1,"")).andExpect(status().isConflict());
        qualify(owner,lead);
        UUID key = randomUUID();
        String body = draft(2,"");
        Links result;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> links(convert(owner,lead,key,body),id));
            var retry = pool.submit(() -> links(convert(owner,lead,key,body),id));
            result = first.get(30,TimeUnit.SECONDS);
            assertThat(retry.get(30,TimeUnit.SECONDS)).isEqualTo(result);
        }
        convert(owner,lead,key,body.replace("Discovery","Changed")).andExpect(status().isConflict());
        convert(owner,lead,randomUUID(),draft(3,"")).andExpect(status().isConflict());
        read(owner,lead+"/conversion").andExpect(jsonPath("$.status").value("CONVERTED"))
            .andExpect(jsonPath("$.dealId").value(result.deal().toString()));
        read(owner,lead).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.provenance").value("Synthetic referral"))
            .andExpect(jsonPath("$.permissionBasis").value("DO_NOT_CONTACT"));
        assertThat(created(write(owner,post(root+"/leads").header("Idempotency-Key",receipt),LEAD))).isEqualTo(id);
        read(owner,root+"/accounts").andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(result.account().toString()));
        read(owner,root+"/contacts").andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(result.contact().toString()))
            .andExpect(jsonPath("$[0].accountId").value(result.account().toString()));
        assertDealCount(1);
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,false);
            assertThat(db.queryForObject("""
                select count(*) from lead_conversions c join deals d
                  on d.tenant_id=c.tenant_id and d.id=c.deal_id and d.account_id=c.account_id and d.contact_id=c.contact_id
                where c.tenant_id=? and c.lead_id=? and d.id=? and d.account_id=? and d.contact_id=? and d.pipeline_id=?
                """,Integer.class,tenant,UUID.fromString(id),result.deal(),result.account(),result.contact(),UUID.fromString(pipeline)))
                .isOne();
        });
        String another = create(owner,root+"/leads",LEAD);
        merge(lead,another).andExpect(status().isConflict());
        read(owner,lead).andExpect(jsonPath("$.merged").value(false));
    }

    @Test void retiredLeadCannotQualifyAndCanonicalLeadKeepsHistory() throws Exception {
        String source = root+"/leads/"+create(owner,root+"/leads",LEAD);
        String survivor = create(owner,root+"/leads",LEAD);
        merge(source,survivor).andExpect(status().isOk());
        write(owner,post(source+"/qualification"),"{\"version\":2}").andExpect(status().isConflict());
        String canonical = root+"/leads/"+survivor;
        qualify(owner,canonical);
        links(convert(owner,canonical,randomUUID(),draft(2,"")),survivor);
        read(owner,source).andExpect(jsonPath("$.merged").value(true))
            .andExpect(jsonPath("$.provenance").value("Synthetic referral"));
        assertDealCount(1);
    }

    @Test void requiredContactFieldFailureRollsBackAccountAndAllowsCorrectedRetry() throws Exception {
        String field = create(owner,root+"/fields/contacts","""
            {"name":"Region","type":"CHOICE","required":true,"options":["North","South"]}
            """);
        String lead = root+"/leads/"+create(owner,root+"/leads",LEAD);
        qualify(owner,lead);
        UUID key = randomUUID();
        String fields = ",\"contactCustomFields\":[{\"fieldId\":\""+field+"\",\"version\":1,\"value\":\"North\"}]";
        convert(owner,lead,key,draft(2,fields.replace("North","Unsupported"))).andExpect(status().isBadRequest());
        read(owner,root+"/accounts").andExpect(jsonPath("$.length()").value(0));
        read(owner,root+"/contacts").andExpect(jsonPath("$.length()").value(0));
        assertDealCount(0);
        read(owner,lead+"/conversion").andExpect(jsonPath("$.status").value("QUALIFIED"))
            .andExpect(jsonPath("$.version").value(2));
        String converted = convert(owner,lead,key,draft(2,fields)).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        String contact = JsonPath.read(converted,"$.contactId");
        read(owner,root+"/fields/contacts/records/"+contact).andExpect(jsonPath("$[0].value").value("North"));
        assertDealCount(1);
    }

    @Test void existingLinksMustMatchAndBelongToCurrentWorkspace() throws Exception {
        String outside = "/v1/workspaces/"+workspaces.create(owner,"Other workspace",randomUUID(),randomUUID());
        String foreign = create(owner,outside+"/accounts",ACCOUNT);
        String foreignContact = create(owner,outside+"/contacts",CONTACT.formatted(foreign));
        String account = create(owner,root+"/accounts",ACCOUNT);
        String contact = create(owner,root+"/contacts",CONTACT.formatted(account));
        String wrong = create(owner,root+"/accounts",ACCOUNT);
        String lead = root+"/leads/"+create(owner,root+"/leads",LEAD);
        qualify(owner,lead);
        convert(owner,lead,randomUUID(),draft(2,"").replace(pipeline,pipelineId(outside))).andExpect(status().isNotFound());
        convert(owner,lead,randomUUID(),draft(2,reuse(foreign,foreignContact))).andExpect(status().isNotFound());
        convert(owner,lead,randomUUID(),draft(2,reuse(account,foreignContact))).andExpect(status().isNotFound());
        convert(owner,lead,randomUUID(),draft(2,reuse(wrong,contact))).andExpect(status().isConflict());
        convert(owner,lead,randomUUID(),draft(2,",\"contactId\":\""+contact+"\"")).andExpect(status().isBadRequest());
        assertDealCount(0);
        convert(owner,lead,randomUUID(),draft(2,reuse(account,contact))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.accountId").value(account)).andExpect(jsonPath("$.contactId").value(contact));
        read(owner,root+"/accounts").andExpect(jsonPath("$.length()").value(2));
        read(owner,root+"/contacts").andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].name").value("Existing customer"));
        assertDealCount(1);
    }

    @Test void visibleLeadDoesNotDiscloseLinkedRecordsOutsideCallerScope() throws Exception {
        Principal rep = principal();
        workspaces.invite(owner,tenant,rep.email(),Role.REP,randomUUID(),randomUUID());
        workspaces.accept(rep,tenant,randomUUID(),randomUUID());
        String id = create(rep,root+"/leads",LEAD);
        String lead = root+"/leads/"+id;
        qualify(owner,lead);
        Links converted = links(convert(owner,lead,randomUUID(),draft(2,"")),id);
        read(rep,root+"/accounts/"+converted.account()).andExpect(status().isNotFound());
        read(rep,root+"/contacts/"+converted.contact()).andExpect(status().isNotFound());
        read(rep,lead+"/conversion").andExpect(status().isOk())
            .andExpect(jsonPath("$.leadId").value(id)).andExpect(jsonPath("$.status").value("CONVERTED"))
            .andExpect(jsonPath("$.accountId").isEmpty()).andExpect(jsonPath("$.contactId").isEmpty())
            .andExpect(jsonPath("$.dealId").isEmpty());
        read(owner,lead+"/conversion").andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").value(converted.account().toString()))
            .andExpect(jsonPath("$.contactId").value(converted.contact().toString()))
            .andExpect(jsonPath("$.dealId").value(converted.deal().toString()));
    }

    @Test void staleVersionAndMissingCsrfCannotQualifyOrConvert() throws Exception {
        String lead = root+"/leads/"+create(owner,root+"/leads",LEAD);
        mvc.perform(actor(owner,post(lead+"/qualification")).contentType("application/json").content("{\"version\":1}"))
            .andExpect(status().isForbidden());
        write(owner,post(lead+"/qualification"),"{\"version\":1.5}").andExpect(status().isBadRequest());
        write(owner,post(lead+"/qualification"),"{\"version\":2}").andExpect(status().isConflict());
        qualify(owner,lead);
        mvc.perform(actor(owner,post(lead+"/conversion")).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content(draft(2,""))).andExpect(status().isForbidden());
        convert(owner,lead,randomUUID(),draft(1,"")).andExpect(status().isConflict());
        convert(owner,lead,randomUUID(),draft(2,"").replace("Discovery"," ")).andExpect(status().isBadRequest());
        convert(owner,lead,randomUUID(),draft(2,"").replace("Discovery","x".repeat(161))).andExpect(status().isBadRequest());
        read(owner,lead+"/conversion").andExpect(jsonPath("$.status").value("QUALIFIED"));
        assertDealCount(0);
    }

    @ParameterizedTest @EnumSource(value=Role.class,names="OWNER",mode=EnumSource.Mode.EXCLUDE)
    void onlyEligibleMembersMayConvertVisibleLeads(Role role) throws Exception {
        Principal caller = principal();
        UUID membership = workspaces.invite(owner,tenant,caller.email(),role,randomUUID(),randomUUID());
        workspaces.accept(caller,tenant,randomUUID(),randomUUID());
        String privateLead = root+"/leads/"+create(owner,root+"/leads",LEAD);
        if (role==Role.DELIVERY || role==Role.READ_ONLY) {
            read(caller,privateLead+"/conversion").andExpect(status().isForbidden());
            write(caller,post(privateLead+"/qualification"),"{\"version\":1}").andExpect(status().isForbidden());
            convert(caller,privateLead,randomUUID(),draft(1,"")).andExpect(status().isForbidden());
            return;
        }
        String lead = privateLead;
        if (role!=Role.ADMIN) {
            read(caller,privateLead+"/conversion").andExpect(status().isNotFound());
            write(caller,post(privateLead+"/qualification"),"{\"version\":1}").andExpect(status().isNotFound());
            lead = root+"/leads/"+create(caller,root+"/leads",LEAD);
        }
        qualify(caller,lead);
        if (role!=Role.ADMIN) {
            String hidden = create(owner,root+"/accounts",ACCOUNT);
            String hiddenContact = create(owner,root+"/contacts",CONTACT.formatted(hidden));
            convert(caller,lead,randomUUID(),draft(2,reuse(hidden,hiddenContact))).andExpect(status().isNotFound());
        }
        UUID key = randomUUID();
        convert(caller,lead,key,draft(2,"")).andExpect(status().isCreated());
        workspaces.revoke(owner,tenant,membership,randomUUID());
        convert(caller,lead,key,draft(2,"")).andExpect(status().isNotFound());
        read(caller,lead+"/conversion").andExpect(status().isNotFound());
    }

    private void assertDealCount(int expected) {
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,false);
            assertThat(db.queryForObject("select count(*) from deals where tenant_id=?",Integer.class,tenant)).isEqualTo(expected);
        });
    }

    private static String reuse(String account,String contact) {
        return ",\"accountId\":\""+account+"\",\"contactId\":\""+contact+"\"";
    }

    private String draft(int version,String links) {
        return "{\"version\":"+version+",\"pipelineId\":\""+pipeline+"\",\"dealTitle\":\"Discovery\""+links+"}";
    }

    private record Links(UUID account,UUID contact,UUID deal) {}

    private static Links links(ResultActions result,String id) throws Exception {
        String json = result.andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONVERTED"))
            .andExpect(jsonPath("$.leadId").value(id)).andExpect(jsonPath("$.version").value(3))
            .andReturn().getResponse().getContentAsString();
        return new Links(UUID.fromString(JsonPath.read(json,"$.accountId")),UUID.fromString(JsonPath.read(json,"$.contactId")),
            UUID.fromString(JsonPath.read(json,"$.dealId")));
    }

    private String pipelineId(String workspace) throws Exception {
        String json = read(owner,workspace+"/pipelines").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json,"$[0].id");
    }

    private void qualify(Principal caller,String lead) throws Exception {
        write(caller,post(lead+"/qualification"),"{\"version\":1}").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("QUALIFIED")).andExpect(jsonPath("$.version").value(2));
    }

    private ResultActions convert(Principal caller,String lead,UUID key,String body) throws Exception {
        return write(caller,post(lead+"/conversion").header("Idempotency-Key",key),body);
    }

    private ResultActions merge(String source,String survivor) throws Exception {
        return write(owner,post(source+"/merge").header("Idempotency-Key",randomUUID()),
            "{\"survivorId\":\""+survivor+"\",\"confirmation\":\"MERGE\"}");
    }

    private static Principal principal() {
        String subject = randomUUID().toString();
        return new Principal("https://issuer.example.test",subject,subject+"@example.test");
    }

    private MockHttpServletRequestBuilder actor(Principal caller,MockHttpServletRequestBuilder request) {
        return request.with(oidcLogin().idToken(token -> token.issuer(caller.issuer()).subject(caller.subject())
            .claim("email",caller.email()).claim("email_verified",true)));
    }

    private ResultActions read(Principal caller,String path) throws Exception {
        return mvc.perform(actor(caller,get(path)));
    }

    private ResultActions write(Principal caller,MockHttpServletRequestBuilder request,String body) throws Exception {
        return mvc.perform(actor(caller,request).with(csrf()).contentType("application/json").content(body));
    }

    private static String created(ResultActions response) throws Exception {
        String json = response.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json,"$.id");
    }

    private String create(Principal caller,String path,String body) throws Exception {
        return created(write(caller,post(path).header("Idempotency-Key",randomUUID()),body));
    }
}
