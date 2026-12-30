package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.*;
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

/** The internal release: optional features off and workspace creation limited to one approved address. */
@SpringBootTest(properties={"crm.agents.enabled=false","crm.voice.enabled=false","crm.gmail.enabled=false",
    "crm.workspace-creators= Approved@Example.test ","crm.gmail.sender=approved@example.test","crm.gmail.id=x","crm.gmail.secret=x",
    "crm.gmail.key=abababababababababababababababababababababababababababababababab"})
class SafeDefaultsIT {
    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired TransactionTemplate tx;
    private final Principal owner=new Principal("https://issuer.example.test",randomUUID().toString(),"approved@example.test");
    private final Principal other=new Principal("https://issuer.example.test",randomUUID().toString(),"other@example.test");
    private MockMvc mvc;

    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
    }
    private ResultActions call(Principal user,MockHttpServletRequestBuilder request,String body) throws Exception {
        return mvc.perform(request.with(oidcLogin().idToken(token->token.issuer(user.issuer()).subject(user.subject())
            .claim("email",user.email()).claim("email_verified",true))).with(csrf()).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content(body));
    }

    @Test void refusesOptionalFeaturesAndUnapprovedWorkspaces() throws Exception {
        call(other,post("/v1/workspaces"),"{\"name\":\"Mine\"}").andExpect(status().isForbidden());
        call(other,get("/v1/session"),"").andExpect(jsonPath("$.canCreateWorkspaces").value(false));
        String root="/v1/workspaces/"+JsonPath.read(call(owner,post("/v1/workspaces"),"{\"name\":\"Approved\"}")
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),"$.id");
        call(owner,get("/v1/session"),"").andExpect(jsonPath("$.canCreateWorkspaces").value(true))
            .andExpect(jsonPath("$.features.ai").value(false)).andExpect(jsonPath("$.features.voice").value(false))
            .andExpect(jsonPath("$.features.gmail").value(false)).andExpect(jsonPath("$.workspaces[0].timeZone").value("Asia/Kolkata"));
        String lead=JsonPath.read(call(owner,post(root+"/leads"),"""
            {"name":"Example","source":"OTHER","channel":"PHONE","provenance":"Synthetic","permissionBasis":"UNKNOWN"}
            """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
        for(String mode:new String[]{"ENQUIRY","EMAIL","VOICE"})
            call(owner,post(root+"/agents/"+lead),"{\"mode\":\"%s\",\"version\":1,\"delayMinutes\":0}".formatted(mode)).andExpect(status().isServiceUnavailable());
        String run=root+"/agents/"+lead+"/"+randomUUID();
        call(owner,post(run+"/voice"),"").andExpect(status().isServiceUnavailable());
        call(owner,get(root+"/gmail"),"").andExpect(jsonPath("$.available").value(false));
        call(owner,post(root+"/gmail/connect"),"").andExpect(status().isForbidden());
        call(owner,post(run+"/email"),"{\"draft\":\"x\",\"recipient\":\"a@b.dev\",\"evidence\":\"Synthetic opt-in\"}").andExpect(status().isServiceUnavailable());
    }

    @Test void datesFollowTheWorkspaceTimeZone() throws Exception {
        UUID tenant=workspaces.create(owner,"Zones",randomUUID(),randomUUID());
        String path="/v1/workspaces/"+tenant;
        // These two zones are 25 hours apart, so they never share a date.
        for(String zone:new String[]{"Pacific/Kiritimati","Pacific/Niue"}) {
            int version=zone.endsWith("Niue")?2:1;
            call(owner,patch(path),"{\"version\":%d,\"timeZone\":\"%s\"}".formatted(version,zone)).andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value(zone)).andExpect(jsonPath("$.version").value(version+1));
            var today=tx.execute(s->{ workspaces.scopeWorkspace(owner,tenant,false); return workspaces.today(tenant); });
            assertThat(today).isEqualTo(LocalDate.now(ZoneId.of(zone)));
        }
        call(owner,patch(path),"{\"version\":1,\"timeZone\":\"Asia/Kolkata\"}").andExpect(status().isConflict());
        call(owner,patch(path),"{\"version\":3,\"timeZone\":\"Mars/Base\"}").andExpect(status().isBadRequest());
        call(other,patch(path),"{\"version\":3,\"timeZone\":\"Asia/Kolkata\"}").andExpect(status().isNotFound());
        workspaces.invite(owner,tenant,other.email(),Role.MANAGER,randomUUID(),randomUUID());
        workspaces.accept(other,tenant,randomUUID(),randomUUID());
        call(other,patch(path),"{\"version\":3,\"timeZone\":\"Asia/Kolkata\"}").andExpect(status().isForbidden());
    }
}
