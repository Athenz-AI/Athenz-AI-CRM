package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class DealIT {
    @Autowired WorkspaceService workspaces;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    private static final String WIN = ",\"amount\":\"1280.1234\",\"currency\":\"INR\",\"closeDate\":\"2028-02-29\"";
    private static final String LOSS = ",\"lostReason\":\"Budget postponed\"";
    private static final String ACCOUNT = "{\"name\":\"Synthetic studio\"}";
    private static final String CONTACT = """
        {"name":"Morgan Example","accountId":"%s","provenance":"Synthetic meeting"}
        """;
    private final Principal owner = principal();
    private MockMvc mvc;
    private UUID tenant;
    private String root;
    private String deals;
    private String account;
    private String contact;
    private String pipeline;
    private List<String> stages;
    private String draft;

    @BeforeEach void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant = workspaces.create(owner,"Deal workspace",randomUUID(),randomUUID());
        root = "/v1/workspaces/"+tenant;
        deals = root+"/deals";
        account = create(root+"/accounts",ACCOUNT);
        contact = create(root+"/contacts",CONTACT.formatted(account));
        String pipelines = read(owner,root+"/pipelines").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        pipeline = JsonPath.read(pipelines,"$[0].id");
        stages = JsonPath.read(pipelines,"$[0].stages[*].id");
        draft = """
            {"title":"Website redesign","accountId":"%s","contactId":"%s","pipelineId":"%s"}
            """.formatted(account,contact,pipeline).strip();
    }

    @Test void closeReopenAndLossPreserveVersionedStageHistory() throws Exception {
        String path = deals+"/"+create(deals,draft);
        read(owner,path).andExpect(jsonPath("$.stageId").value(stages.getFirst())).andExpect(jsonPath("$.version").value(1));
        move(owner,path,1,6,WIN).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("WON"))
            .andExpect(jsonPath("$.amount").value("1280.1234")).andExpect(jsonPath("$.currency").value("INR"))
            .andExpect(jsonPath("$.closeDate").value("2028-02-29")).andExpect(jsonPath("$.version").value(2));
        move(owner,path,1,7,LOSS).andExpect(status().isConflict());
        move(owner,path,2,1,"").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("OPEN"))
            .andExpect(jsonPath("$.amount").isEmpty()).andExpect(jsonPath("$.currency").isEmpty())
            .andExpect(jsonPath("$.closeDate").isEmpty());
        move(owner,path,3,7,LOSS).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("LOST"))
            .andExpect(jsonPath("$.lostReason").value("Budget postponed"));
        read(owner,path+"/history").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[0].version").value(4)).andExpect(jsonPath("$[0].lostReason").value("Budget postponed"))
            .andExpect(jsonPath("$[0].fromStageId").value(stages.get(1))).andExpect(jsonPath("$[0].toStageId").value(stages.get(7)))
            .andExpect(jsonPath("$[1].outcome").value("OPEN")).andExpect(jsonPath("$[2].amount").value("1280.1234"))
            .andExpect(jsonPath("$[2].currency").value("INR")).andExpect(jsonPath("$[2].closeDate").value("2028-02-29"))
            .andExpect(jsonPath("$[3].fromStageId").isEmpty()).andExpect(jsonPath("$[3].toStageId").value(stages.getFirst()));
        read(owner,path+"/history?after=3").andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].version").value(2));
        move(owner,path,4,2,"").andExpect(status().isOk()).andExpect(jsonPath("$.lostReason").isEmpty());
    }

    @Test void invalidClosingInputsHaveNoRecordOrHistorySideEffects() throws Exception {
        String path = deals+"/"+create(deals,draft);
        for (String invalid : List.of("",WIN.replace("1280.1234","0"),WIN.replace("1280.1234","-8"),
                WIN.replace("1280.1234","1.00001"),WIN.replace("1280.1234","1e3"),
                WIN.replace("\"1280.1234\"","1280"),WIN.replace("INR","ZZZ"),WIN.replace("INR","inr"),
                WIN.replace("2028-02-29","2027-02-29"),WIN.replace(",\"currency\":\"INR\"",""),
                WIN.replace(",\"closeDate\":\"2028-02-29\"",""),WIN+LOSS)) {
            move(owner,path,1,6,invalid).andExpect(status().isBadRequest());
        }
        move(owner,path,1,7,"").andExpect(status().isBadRequest());
        move(owner,path,1,7,LOSS.replace("Budget postponed"," ")).andExpect(status().isBadRequest());
        move(owner,path,1,7,LOSS+WIN).andExpect(status().isBadRequest());
        move(owner,path,1,1,WIN).andExpect(status().isBadRequest());
        move(owner,path,1,0,"").andExpect(status().isConflict());
        write(owner,patch(path),transition("1.5",stages.get(1),"")).andExpect(status().isBadRequest());
        mvc.perform(actor(owner,patch(path)).contentType("application/json").content(transition("1",stages.get(1),"")))
            .andExpect(status().isForbidden());
        read(owner,path).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.stageId").value(stages.getFirst()));
        read(owner,path+"/history").andExpect(jsonPath("$.length()").value(1));
    }

    @Test void concurrentMovesCommitOnlyOneHistoryEntryAndAuditFailureRollsBack() throws Exception {
        String id = create(deals,draft);
        String path = deals+"/"+id;
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("update deals set stage_id=?::uuid,version=version+1 where tenant_id=? and id=?::uuid",
                stages.get(1),tenant,id);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("request_id");
        read(owner,path).andExpect(jsonPath("$.version").value(1));
        read(owner,path+"/history").andExpect(jsonPath("$.length()").value(1));
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> move(owner,path,1,6,WIN).andReturn().getResponse().getStatus());
            var second = workers.submit(() -> move(owner,path,1,7,LOSS).andReturn().getResponse().getStatus());
            assertThat(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200,409);
        }
        String json = read(owner,path).andExpect(jsonPath("$.version").value(2)).andReturn().getResponse().getContentAsString();
        String outcome = JsonPath.read(json,"$.outcome");
        assertThat(outcome).isIn("WON","LOST");
        read(owner,path+"/history").andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].version").value(2)).andExpect(jsonPath("$[0].outcome").value(outcome));
    }

    @Test void replayFilteringPagingEditsAndArchiveRetainOneCreationReceipt() throws Exception {
        UUID key = randomUUID();
        String id = created(submit(owner,key,draft));
        assertThat(created(submit(owner,key,draft))).isEqualTo(id);
        submit(owner,key,draft.replace("Website","Mobile")).andExpect(status().isConflict());
        String later = create(deals,draft.replace("}",",\"unassigned\":true}"));
        read(owner,deals+"?ownership=UNASSIGNED").andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(later));
        read(owner,deals+"?limit=1").andExpect(jsonPath("$[0].id").value(later));
        read(owner,deals+"?after="+read(owner,deals+"?limit=1").andExpect(jsonPath("$[0].id").value(later)).andReturn().getResponse().getHeader(Cursors.HEADER)+"&limit=1").andExpect(jsonPath("$[0].id").value(id));
        read(owner,deals+"?limit=101").andExpect(status().isBadRequest());
        String path = deals+"/"+id;
        write(owner,put(path),"{\"version\":1,\"title\":\"Updated\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.title").value("Updated"));
        move(owner,path,2,1,"").andExpect(status().isOk());
        read(owner,deals+"?pipelineId="+pipeline+"&stageId="+stages.get(1)).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(id));
        write(owner,post(path+"/archive"),"{\"version\":2}").andExpect(status().isConflict());
        write(owner,post(path+"/archive"),"{\"version\":3}").andExpect(status().isOk())
            .andExpect(jsonPath("$.archivedAt").isString());
        move(owner,path,4,6,WIN).andExpect(status().isConflict());
        write(owner,put(path),"{\"version\":4,\"title\":\"Archived\"}").andExpect(status().isConflict());
        assertThat(created(submit(owner,key,draft))).isEqualTo(id);
        read(owner,deals+"?state=ARCHIVED").andExpect(jsonPath("$[0].id").value(id));
        read(owner,deals).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(later));
        read(owner,path+"/history").andExpect(jsonPath("$.length()").value(2));
    }

    @Test void foreignStageAndCustomerLinksAreRejected() throws Exception {
        String outside = "/v1/workspaces/"+workspaces.create(owner,"Outside",randomUUID(),randomUUID());
        String foreignAccount = create(outside+"/accounts",ACCOUNT);
        String foreignContact = create(outside+"/contacts",CONTACT.formatted(foreignAccount));
        String pipelines = read(owner,outside+"/pipelines").andReturn().getResponse().getContentAsString();
        String foreignPipeline = JsonPath.read(pipelines,"$[0].id");
        String foreignStage = JsonPath.read(pipelines,"$[0].stages[1].id");
        submit(owner,randomUUID(),draft.replace(account,foreignAccount)).andExpect(status().isNotFound());
        submit(owner,randomUUID(),draft.replace(contact,foreignContact)).andExpect(status().isNotFound());
        submit(owner,randomUUID(),draft.replace(pipeline,foreignPipeline)).andExpect(status().isNotFound());
        String mismatch = create(root+"/accounts",ACCOUNT);
        submit(owner,randomUUID(),draft.replace(account,mismatch)).andExpect(status().isConflict());
        String id = create(deals,draft);
        String path = deals+"/"+id;
        write(owner,patch(path),transition("1",foreignStage,"")).andExpect(status().isNotFound());
        read(owner,outside+"/deals/"+id+"/history").andExpect(status().isNotFound());
        read(owner,outside+"/deals?after="+id).andExpect(status().isBadRequest());
        read(owner,path+"/history").andExpect(jsonPath("$.length()").value(1));
        write(owner,post(root+"/accounts/"+account+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        submit(owner,randomUUID(),draft).andExpect(status().isConflict());
    }

    @Test void sharedEditorCannotSeePrivateCustomerReferencesAndLosesAccessOnRevocation() throws Exception {
        Principal rep = principal();
        UUID member = join(rep,Role.REP);
        String id = create(deals,draft);
        String path = deals+"/"+id;
        read(rep,path).andExpect(status().isNotFound());
        read(rep,path+"/history").andExpect(status().isNotFound());
        submit(rep,randomUUID(),draft).andExpect(status().isNotFound());
        String access = root+"/access/deals/"+id;
        write(owner,put(access),"{\"version\":1,\"ownerId\":null,\"memberIds\":[\""+member+"\"]}").andExpect(status().isOk());
        read(rep,path).andExpect(status().isOk()).andExpect(jsonPath("$.accountId").isEmpty())
            .andExpect(jsonPath("$.contactId").isEmpty());
        read(rep,deals).andExpect(jsonPath("$[0].accountId").isEmpty()).andExpect(jsonPath("$[0].contactId").isEmpty());
        move(rep,path,2,1,"").andExpect(status().isOk()).andExpect(jsonPath("$.accountId").isEmpty())
            .andExpect(jsonPath("$.contactId").isEmpty());
        read(rep,path+"/history").andExpect(jsonPath("$.length()").value(2));
        write(owner,put(access),"{\"version\":3,\"ownerId\":null,\"memberIds\":[]}").andExpect(status().isOk());
        read(rep,path+"/history").andExpect(status().isNotFound());
        move(rep,path,4,2,"").andExpect(status().isNotFound());
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(rep,tenant,false);
            assertThat(db.queryForObject("select count(*) from deal_stage_history where tenant_id=? and deal_id=?::uuid",
                Integer.class,tenant,id)).isZero();
        });
    }

    @ParameterizedTest @EnumSource(value=Role.class,names={"DELIVERY","READ_ONLY"})
    void deniesNonSalesRoles(Role role) throws Exception {
        Principal caller = principal();
        join(caller,role);
        String path = deals+"/"+create(deals,draft);
        read(caller,deals).andExpect(status().isForbidden());
        read(caller,path+"/history").andExpect(status().isForbidden());
        submit(caller,randomUUID(),draft).andExpect(status().isForbidden());
        move(caller,path,1,1,"").andExpect(status().isForbidden());
    }

    private ResultActions move(Principal caller,String path,int version,int stage,String extra) throws Exception {
        return write(caller,patch(path),transition(Integer.toString(version),stages.get(stage),extra));
    }

    private static String transition(String version,String stage,String extra) {
        return "{\"version\":"+version+",\"stageId\":\""+stage+"\""+extra+"}";
    }

    private static Principal principal() {
        String subject = randomUUID().toString();
        return new Principal("https://issuer.example.test",subject,subject+"@example.test");
    }

    private UUID join(Principal caller,Role role) {
        workspaces.invite(owner,tenant,caller.email(),role,randomUUID(),randomUUID());
        return workspaces.accept(caller,tenant,randomUUID(),randomUUID());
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

    private ResultActions submit(Principal caller,UUID key,String body) throws Exception {
        return write(caller,post(deals).header("Idempotency-Key",key),body);
    }

    private static String created(ResultActions response) throws Exception {
        String json = response.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json,"$.id");
    }

    private String create(String path,String body) throws Exception {
        return created(write(owner,post(path).header("Idempotency-Key",randomUUID()),body));
    }
}
