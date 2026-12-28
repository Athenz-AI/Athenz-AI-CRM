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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class PipelineIT {
    @Autowired WorkspaceService workspaces;
    @Autowired WebApplicationContext context;

    private static final String OPEN = stage(null,"Discovery",20,"OPEN");
    private static final String REVIEW = stage(null,"Review",65,"OPEN");
    private static final String WON = stage(null,"Won",100,"WON");
    private static final String LOST = stage(null,"Lost",0,"LOST");
    private static final String DRAFT = draft("Retainers",OPEN,REVIEW,WON,LOST);
    private final Principal owner = principal();
    private MockMvc mvc;
    private UUID tenant;
    private String path;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant = workspaces.create(owner,"Pipeline studio",randomUUID(),randomUUID());
        path = pipelines(tenant);
    }

    @Test void seedsAgencyAndReplaysOneCreationWithoutDuplicatingStages() throws Exception {
        String seed = read(owner,path).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andReturn().getResponse().getContentAsString();
        String name = JsonPath.read(seed,"$[0].name");
        assertThat(name).isEqualTo("Agency");
        List<String> names = JsonPath.read(seed,"$[0].stages[*].name");
        assertThat(names).containsExactly("New","Contacted","Qualified","Discovery booked","Proposal sent","Negotiation","Won","Lost");
        List<Integer> probabilities = JsonPath.read(seed,"$[0].stages[*].probability");
        assertThat(probabilities).containsExactly(5,10,25,40,60,80,100,0);
        List<String> outcomes = JsonPath.read(seed,"$[0].stages[*].outcome");
        assertThat(outcomes).containsExactly("OPEN","OPEN","OPEN","OPEN","OPEN","OPEN","WON","LOST");
        UUID key = randomUUID();
        Pipeline original = created(submit(owner,path,key,DRAFT));
        Pipeline replay = created(submit(owner,path,key,DRAFT));
        assertThat(replay).isEqualTo(original);
        assertThat(original.ids()).hasSize(4).doesNotHaveDuplicates();
        submit(owner,path,key,DRAFT.replace("Retainers","Recurring")).andExpect(status().isConflict());
        submit(owner,path,randomUUID(),DRAFT).andExpect(status().isConflict());
        read(owner,path).andExpect(jsonPath("$.length()").value(2));
    }

    @ParameterizedTest @EnumSource(Role.class)
    void readsAndMutationsFollowActiveWorkspaceRole(Role role) throws Exception {
        Principal caller = role==Role.OWNER ? owner : principal();
        UUID member = null;
        if (role!=Role.OWNER) {
            workspaces.invite(owner,tenant,caller.email(),role,randomUUID(),randomUUID());
            member = workspaces.accept(caller,tenant,randomUUID(),randomUUID());
        }
        boolean admin = role==Role.OWNER || role==Role.ADMIN;
        boolean sales = admin || role==Role.MANAGER || role==Role.REP;
        Pipeline saved = created(submit(owner,path,randomUUID(),DRAFT));
        read(caller,path).andExpect(status().is(sales ? 200 : 403));
        submit(caller,path,randomUUID(),draft("Support",OPEN,WON,LOST)).andExpect(status().is(admin ? 201 : 403));
        edit(caller,path,saved,renamed(saved,"Design")).andExpect(status().is(admin ? 200 : 403));
        if (member!=null) {
            workspaces.revoke(owner,tenant,member,randomUUID());
            read(caller,path).andExpect(status().isNotFound());
            submit(caller,path,randomUUID(),draft("Revoked",OPEN,WON,LOST)).andExpect(status().isNotFound());
        }
    }

    @Test void rejectsInvalidShapeOrderProbabilityNamesAndMissingCsrf() throws Exception {
        mvc.perform(actor(owner,post(path)).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content(DRAFT)).andExpect(status().isForbidden());
        String many = java.util.stream.IntStream.range(0,29)
            .mapToObj(i -> stage(null,"Step "+i,25,"OPEN")).collect(java.util.stream.Collectors.joining(","));
        for (String invalid : List.of(
                draft(" ",OPEN,WON,LOST),draft("x".repeat(81),OPEN,WON,LOST),
                draft("Short",WON,LOST),draft("Long",many,WON,LOST),
                draft("Repeated",OPEN,OPEN,WON,LOST),draft("Order",OPEN,LOST,WON),
                draft("No win",OPEN,REVIEW,LOST),draft("No loss",OPEN,REVIEW,WON),
                draft("Duplicate outcome",OPEN,WON,WON,LOST),
                DRAFT.replace("Discovery"," "),DRAFT.replace(":20,",":20.5,"),DRAFT.replace(":20,",":-1,"),
                DRAFT.replace(":20,",":101,"),DRAFT.replace(":100,",":99,"),DRAFT.replace(":0,",":1,"),
                DRAFT.replace("\"OPEN\"","\"OTHER\""),draft("Preset",stage(randomUUID(),"Intake",5,"OPEN"),WON,LOST))) {
            submit(owner,path,randomUUID(),invalid).andExpect(status().isBadRequest());
        }
        read(owner,path).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void retainsIdsWhenReorderingAndRejectsRemovedOrRepurposedStages() throws Exception {
        Pipeline saved = created(submit(owner,path,randomUUID(),DRAFT));
        List<UUID> ids = saved.ids();
        String first = stage(ids.get(0),"Discovery",20,"OPEN");
        String second = stage(ids.get(1),"Review",65,"OPEN");
        String won = stage(ids.get(2),"Won",100,"WON");
        String lost = stage(ids.get(3),"Lost",0,"LOST");
        edit(owner,path,saved,versioned("Removed",first,won,lost)).andExpect(status().isConflict());
        edit(owner,path,saved,versioned("Changed",first,second,stage(ids.get(3),"Won",100,"WON"),
            stage(ids.get(2),"Lost",0,"LOST"))).andExpect(status().isConflict());
        edit(owner,path,saved,versioned("Duplicate",first,stage(ids.get(0),"Another",50,"OPEN"),won,lost))
            .andExpect(status().isBadRequest());
        String changed = versioned("Updated",stage(ids.get(1),"Intake",10,"OPEN"),first,
            stage(null,"Decision",85,"OPEN"),won,lost);
        edit(owner,path,saved,changed).andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.stages.length()").value(5))
            .andExpect(jsonPath("$.stages[0].id").value(ids.get(1).toString()))
            .andExpect(jsonPath("$.stages[0].name").value("Intake")).andExpect(jsonPath("$.stages[0].probability").value(10))
            .andExpect(jsonPath("$.stages[1].id").value(ids.get(0).toString()))
            .andExpect(jsonPath("$.stages[2].id").isString()).andExpect(jsonPath("$.stages[2].name").value("Decision"))
            .andExpect(jsonPath("$.stages[3].id").value(ids.get(2).toString()))
            .andExpect(jsonPath("$.stages[4].id").value(ids.get(3).toString()));
        edit(owner,path,saved,changed).andExpect(status().isConflict());
        read(owner,path).andExpect(jsonPath("$[?(@.name == 'Updated')].stages[0].name")
            .value(org.hamcrest.Matchers.contains("Intake")));
    }

    @Test void rejectsCrossWorkspaceAndCrossPipelineStageLinksAndCursors() throws Exception {
        String outside = pipelines(workspaces.create(owner,"Outside",randomUUID(),randomUUID()));
        UUID key = randomUUID();
        Pipeline local = created(submit(owner,path,key,DRAFT));
        Pipeline foreign = created(submit(owner,outside,key,DRAFT));
        Pipeline other = created(submit(owner,path,randomUUID(),DRAFT.replace("Retainers","Branding")));
        read(owner,path+"?after="+foreign.id()).andExpect(status().isNotFound());
        edit(owner,path,foreign,renamed(foreign,"Foreign")).andExpect(status().isNotFound());
        for (Pipeline source : List.of(other,foreign)) {
            String changed = renamed(local,"Wrong").replace(local.ids().getFirst().toString(),source.ids().getFirst().toString());
            edit(owner,path,local,changed).andExpect(status().isNotFound());
        }
        edit(owner,path,local,renamed(local,"Valid")).andExpect(status().isOk());
        read(owner,outside).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[?(@.name == 'Retainers')].version").value(org.hamcrest.Matchers.contains(1)));
    }

    @Test void concurrentCreatesReplayAndOnlyOneCompetingEditWins() throws Exception {
        UUID key = randomUUID();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> created(submit(owner,path,key,DRAFT)));
            var two = pool.submit(() -> created(submit(owner,path,key,DRAFT)));
            Pipeline saved = one.get(30,TimeUnit.SECONDS);
            assertThat(two.get(30,TimeUnit.SECONDS)).isEqualTo(saved);
            var first = pool.submit(() -> edit(owner,path,saved,renamed(saved,"First")).andReturn().getResponse().getStatus());
            var second = pool.submit(() -> edit(owner,path,saved,renamed(saved,"Second")).andReturn().getResponse().getStatus());
            assertThat(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        read(owner,path).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[?(@.version == 2)]").value(org.hamcrest.Matchers.hasSize(1)));
    }

    private record Pipeline(UUID id,List<UUID> ids) {}

    private static Pipeline created(ResultActions response) throws Exception {
        String json = response.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(json,"$.id");
        List<String> ids = JsonPath.read(json,"$.stages[*].id");
        return new Pipeline(UUID.fromString(id),ids.stream().map(UUID::fromString).toList());
    }

    private static String stage(UUID id,String name,int probability,String outcome) {
        String identity = id==null ? "" : "\"id\":\""+id+"\",";
        return "{"+identity+"\"name\":\""+name+"\",\"probability\":"+probability+",\"outcome\":\""+outcome+"\"}";
    }

    private static String draft(String name,String... stages) {
        return "{\"name\":\""+name+"\",\"stages\":["+String.join(",",stages)+"]}";
    }

    private static String versioned(String name,String... stages) {
        return "{\"version\":1,"+draft(name,stages).substring(1);
    }

    private static String renamed(Pipeline saved,String name) {
        List<UUID> ids = saved.ids();
        return versioned(name,stage(ids.get(0),"Discovery",20,"OPEN"),stage(ids.get(1),"Review",65,"OPEN"),
            stage(ids.get(2),"Won",100,"WON"),stage(ids.get(3),"Lost",0,"LOST"));
    }

    private static Principal principal() {
        String subject = randomUUID().toString();
        return new Principal("https://issuer.example.test",subject,subject+"@example.test");
    }

    private static String pipelines(UUID id) { return "/v1/workspaces/"+id+"/pipelines"; }

    private MockHttpServletRequestBuilder actor(Principal caller,MockHttpServletRequestBuilder request) {
        return request.with(oidcLogin().idToken(token -> token.issuer(caller.issuer()).subject(caller.subject())
            .claim("email",caller.email()).claim("email_verified",true)));
    }

    private ResultActions read(Principal caller,String url) throws Exception {
        return mvc.perform(actor(caller,get(url)));
    }

    private ResultActions submit(Principal caller,String url,UUID key,String body) throws Exception {
        return mvc.perform(actor(caller,post(url)).header("Idempotency-Key",key).with(csrf())
            .contentType("application/json").content(body));
    }

    private ResultActions edit(Principal caller,String url,Pipeline saved,String body) throws Exception {
        return mvc.perform(actor(caller,put(url+"/"+saved.id())).with(csrf()).contentType("application/json").content(body));
    }
}
