package ai.athenz.crm.agents;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.agents.AgentService.Mode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

@SpringBootTest(properties={"crm.agents.enabled=true","crm.agents.backoff-seconds=0","crm.gmail.sender=sender@example.test",
    "crm.gmail.id=test-client","crm.gmail.secret=test-secret",
    "crm.gmail.key=cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd"})
class AgentIT {
    @Autowired WorkspaceService workspaces;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;

    private final Principal owner = new Principal("https://issuer.example.test",randomUUID().toString(),"sender@example.test");
    private MockMvc mvc;
    private UUID tenant;
    private String root;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant = workspaces.create(owner,"Field workspace",randomUUID(),randomUUID());
        root = "/v1/workspaces/"+tenant;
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

    private static UUID created(ResultActions response) throws Exception {
        String json = response.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(json,"$.id");
        return UUID.fromString(id);
    }

    private UUID create(Principal caller,String kind,String body) throws Exception {
        return created(write(caller,post(root+"/"+kind).header("Idempotency-Key",randomUUID()),body));
    }

    private String lead() throws Exception {
        return root+"/agents/"+create(owner,"leads","""
            {"source":"EVENT","channel":"EMAIL","provenance":"Synthetic","permissionBasis":"DO_NOT_CONTACT",
             "name":"Example","company":"","email":"demo@example.test","phone":"","domain":""}
            """);
    }
    private static final String DRAFT="{\"mode\":\"ENQUIRY\",\"version\":1,\"delayMinutes\":60}";

    @Test void queuesOnceAndCanCancelButNeverApproveQueuedWork() throws Exception {
        String path=lead();
        UUID key=randomUUID();
        var result=write(owner,post(path).header("Idempotency-Key",key),DRAFT)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("QUEUED"));
        String id=JsonPath.read(result.andReturn().getResponse().getContentAsString(),"$.id");
        write(owner,post(path).header("Idempotency-Key",key),DRAFT).andExpect(jsonPath("$.id").value(id));
        write(owner,post(path).header("Idempotency-Key",key),DRAFT.replace("60","20")).andExpect(status().isConflict());
        write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT).andExpect(status().isConflict());
        read(owner,root+"/agents").andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Example"));
        String review="{\"mode\":\"ENQUIRY\",\"decision\":\"APPROVED\",\"draft\":\"test\"}";
        write(owner,post(path+"/"+id),review).andExpect(status().isConflict());
        write(owner,post(path+"/"+id),review.replace("APPROVED","CANCELLED")).andExpect(jsonPath("$.status").value("CANCELLED"));
        read(owner,path+"?mode=ENQUIRY").andExpect(jsonPath("$[0].status").value("CANCELLED"));
        assertThat(db.queryForObject("select count(*) from agent_runs",Integer.class)).isZero();
    }

    @Test void blocksSuppressedOutreachWrongVersionAndForeignReaders() throws Exception {
        String path=lead();
        for(String mode:new String[]{"EMAIL","VOICE"})
            write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT.replace("ENQUIRY",mode))
                .andExpect(status().isConflict());
        write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT.replace(":1,",":2,")).andExpect(status().isConflict());
        write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT.replace("60","-1")).andExpect(status().isBadRequest());
        mvc.perform(actor(owner,post(path)).header("Idempotency-Key",randomUUID()).contentType("application/json").content(DRAFT))
            .andExpect(status().isForbidden());
        read(principal(),path+"?mode=ENQUIRY").andExpect(status().isNotFound());
        var reader=principal();
        join(reader,Role.READ_ONLY);
        read(reader,path+"?mode=ENQUIRY").andExpect(status().isForbidden());
        write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT).andExpect(status().isOk());
        var admin=principal();
        join(admin,Role.ADMIN);
        read(admin,root+"/agents").andExpect(jsonPath("$.length()").value(0));
        read(admin,path+"?mode=ENQUIRY").andExpect(jsonPath("$.length()").value(0));
    }
    @MockitoBean LocalModel model;
    @MockitoBean LocalVoice voice;
    @Autowired AgentService agents;

    private String run(String path,String mode,int version,String expected) throws Exception {
        String input=DRAFT.replace("ENQUIRY",mode).replace("60","0").replace(":1,",":"+version+",");
        String response=write(owner,post(path).header("Idempotency-Key",randomUUID()),input)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id=JsonPath.read(response,"$.id");
        for(int i=0;i<30;i++) {
            agents.dispatch();
            var json=read(owner,path+"?mode="+mode).andReturn().getResponse().getContentAsString();
            if(expected.equals(JsonPath.read(json,"$[0].status"))) return path+"/"+id;
            Thread.sleep(50);
        }
        throw new AssertionError("Missing state "+expected);
    }
    @Test void reviewMemoryAndFailureIsolation() throws Exception {
        var path=lead();
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Check scope",9))
            .thenReturn(new LocalModel.Output("Second draft",10)).thenThrow(new java.io.IOException("offline"));
        String first=run(path,"ENQUIRY",1,"REVIEW");
        var decision="{\"mode\":\"ENQUIRY\",\"decision\":\"APPROVED\",\"draft\":\"Ask about scope\"}";
        write(owner,post(first),decision.replace("Ask about scope"," ")).andExpect(status().isConflict());
        write(owner,post(first),decision).andExpect(jsonPath("$.revision").value("Ask about scope"));
        write(owner,post(first),decision).andExpect(status().isConflict());
        var second=run(path,"ENQUIRY",1,"REVIEW");
        verify(model).generate(anyString(),argThat(data->data.containsValue("Ask about scope")));
        write(owner,post(second),decision.replace("APPROVED","REJECTED")).andExpect(jsonPath("$.status").value("REJECTED"));
        run(path,"ENQUIRY",1,"FAILED");
        read(owner,path+"?mode=ENQUIRY").andExpect(jsonPath("$[0].draft").value(""));
    }
    @Test void emailAndVoiceRequireDueRecordAndValidReviewState() throws Exception {
        var date=create(owner,"fields/leads","""
            {"name":"Next follow-up","type":"DATE","required":false,"options":[]}
            """);
        String data="""
            {"source":"EVENT","channel":"PHONE","provenance":"Synthetic","permissionBasis":"CONSENT_RECORDED",
            "name":"Example","company":"","email":"demo@example.test","phone":"+12025550117","domain":"",
            "customFields":[{"fieldId":"%s","version":1,"value":"2020-01-01"}]}
            """.formatted(date);
        String path=root+"/agents/"+create(owner,"leads",data);
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Phone check",10));
        when(voice.synthesize("Phone check")).thenReturn("UklGRg==");
        var email=run(path,"EMAIL",1,"REVIEW");
        write(owner,post(email+"/voice"),"").andExpect(status().isNotFound());
        var call=run(path,"VOICE",1,"REVIEW");
        write(owner,post(call+"/voice"),"").andExpect(jsonPath("$.wav").value("UklGRg=="));
        write(owner,post(call),"{\"mode\":\"VOICE\",\"decision\":\"REJECTED\",\"draft\":\"\"}").andExpect(status().isOk());
        write(owner,post(call+"/voice"),"").andExpect(status().isConflict());
    }
    private String outreachLead(String channel,String email,String phone,String followUp) throws Exception {
        String fields=read(owner,root+"/fields/leads").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<String> known=JsonPath.read(fields,"$[?(@.name=='Next follow-up')].id");
        String field=known.isEmpty()?create(owner,"fields/leads","""
            {"name":"Next follow-up","type":"DATE","required":false,"options":[]}
            """).toString():known.getFirst();
        String values=followUp==null?"":"{\"fieldId\":\"%s\",\"version\":1,\"value\":\"%s\"}".formatted(field,followUp);
        return root+"/agents/"+create(owner,"leads","""
            {"source":"EVENT","channel":"%s","provenance":"Synthetic","permissionBasis":"CONSENT_RECORDED",
             "name":"Example","company":"","email":"%s","phone":"%s","domain":"","customFields":[%s]}
            """.formatted(channel,email,phone,values));
    }
    // Conflicts share one status, so establish whether the duplicate rule could be the cause.
    private String duplicate(String path,boolean expected) throws Exception {
        read(owner,path.replace("/agents/","/leads/")).andExpect(jsonPath("$.possibleDuplicate").value(expected));
        return path;
    }
    private ResultActions submit(String path,String mode) throws Exception {
        return write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT.replace("ENQUIRY",mode));
    }

    @Test void consentAloneDoesNotMakeOutreachDueOrDeliverable() throws Exception {
        String due="2020-01-01";
        String ready=outreachLead("PHONE","ready@example.test","+12025550101",due);
        submit(ready,"EMAIL").andExpect(status().isOk());
        submit(ready,"VOICE").andExpect(status().isOk());
        for(String followUp:new String[]{null,"2999-01-01"}) {
            String early=outreachLead("PHONE","early"+followUp+"@example.test",followUp==null?"+12025550102":"+12025550103",followUp);
            duplicate(early,false);
            for(String mode:new String[]{"EMAIL","VOICE"}) submit(early,mode).andExpect(status().isConflict());
        }
        submit(duplicate(outreachLead("PHONE","","+12025550104",due),false),"EMAIL").andExpect(status().isConflict());
        submit(duplicate(outreachLead("EMAIL","mail@example.test","+12025550105",due),false),"VOICE").andExpect(status().isConflict());
        submit(duplicate(outreachLead("PHONE","nophone@example.test","",due),false),"VOICE").andExpect(status().isConflict());
        String copy=outreachLead("PHONE","ready@example.test","+12025550106",due);
        submit(duplicate(copy,true),"EMAIL").andExpect(status().isConflict());
    }

    @Test void malformedRequestsAndReviewsLeaveTheRunUnchanged() throws Exception {
        String path=lead();
        for(String invalid:new String[]{
            DRAFT.replace("\"ENQUIRY\"","null"),DRAFT.replace(":1,",":0,"),DRAFT.replace(":1,",":null,"),
            DRAFT.replace("60","null"),DRAFT.replace("60","10081")
        }) write(owner,post(path).header("Idempotency-Key",randomUUID()),invalid).andExpect(status().isBadRequest());
        UUID key=randomUUID();
        String queued=write(owner,post(path).header("Idempotency-Key",key),DRAFT).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        write(owner,post(path).header("Idempotency-Key",key),DRAFT.replace(":1,",":2,")).andExpect(status().isConflict());
        String run=path+"/"+JsonPath.read(queued,"$.id");
        String review="{\"mode\":\"ENQUIRY\",\"decision\":\"REJECTED\",\"draft\":\"\"}";
        for(String invalid:new String[]{
            review.replace("\"REJECTED\"","null"),review.replace("\"\"","null"),review.replace("REJECTED","SENT"),
            review.replace("\"\"","\""+"a".repeat(3001)+"\"")
        }) write(owner,post(run),invalid).andExpect(status().isBadRequest());
        write(owner,post(run),review).andExpect(status().isConflict());
        read(owner,path+"?mode=ENQUIRY").andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].status").value("QUEUED")).andExpect(jsonPath("$[0].revision").value(""));
    }

    @Test void cancellationDuringGenerationDiscardsTheLateDraft() throws Exception {
        String path=lead();
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            String active=read(owner,path+"?mode=ENQUIRY").andExpect(jsonPath("$[0].status").value("RUNNING"))
                .andReturn().getResponse().getContentAsString();
            write(owner,post(path+"/"+JsonPath.read(active,"$[0].id")),
                "{\"mode\":\"ENQUIRY\",\"decision\":\"CANCELLED\",\"draft\":\"\"}").andExpect(status().isOk());
            return new LocalModel.Output("Late draft",10);
        });
        String cancelled=run(path,"ENQUIRY",1,"CANCELLED");
        // A second run proves the dispatcher finished with the first one before the final check.
        reset(model);
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("New draft",10));
        run(path,"ENQUIRY",1,"REVIEW");
        String id=cancelled.substring(cancelled.lastIndexOf('/')+1);
        read(owner,path+"?mode=ENQUIRY").andExpect(jsonPath("$[?(@.id=='"+id+"')].status").value("CANCELLED"))
            .andExpect(jsonPath("$[?(@.id=='"+id+"')].draft").value(""));
    }

    @Test void activeRunsAreCappedPerMember() throws Exception {
        for(int i=0;i<6;i++) submit(outreachLead("PHONE","cap"+i+"@example.test","",null),"ENQUIRY").andExpect(status().isOk());
        submit(outreachLead("PHONE","cap6@example.test","",null),"ENQUIRY").andExpect(status().isTooManyRequests());
    }

    @Test void dealScopeFollowsCommercialAndDeliveryStage() throws Exception {
        String pipelines=read(owner,root+"/pipelines").andReturn().getResponse().getContentAsString();
        String pipeline=JsonPath.read(pipelines,"$[0].id");
        String won=JsonPath.read(pipelines,"$[0].stages[6].id");
        UUID phase=create(owner,"fields/deals","""
            {"name":"Delivery phase","type":"TEXT","required":false,"options":[]}
            """);
        UUID deal=create(owner,"deals","""
            {"title":"Pilot","pipelineId":"%s","details":"Sensor bench prototype",
             "requirements":"Send offline alerts. Contact person@example.test if needed.",
             "deliveryTeam":"Embedded team", "customFields":[{"fieldId":"%s","version":1,"value":"Testing"}]}
            """.formatted(pipeline,phase));
        String path=root+"/agents/"+deal;
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Review scope",20));
        var proposal=run(path,"PROPOSAL",1,"REVIEW");
        write(owner,post(path).header("Idempotency-Key",randomUUID()),DRAFT.replace("ENQUIRY","PROJECT"))
            .andExpect(status().isConflict());
        write(owner,patch(root+"/deals/"+deal),"""
            {"version":1,"stageId":"%s","amount":"100","currency":"USD","closeDate":"2026-03-01"}
            """.formatted(won)).andExpect(status().isOk());
        write(owner,post(proposal),"{\"mode\":\"PROPOSAL\",\"decision\":\"APPROVED\",\"draft\":\"Old\"}").andExpect(status().isConflict());
        run(path,"PROJECT",2,"REVIEW");
        run(path,"HANDOVER",2,"REVIEW");
        for(String instruction:List.of(Mode.PROPOSAL.task,Mode.PROJECT.task,Mode.HANDOVER.task)) {
            verify(model).generate(eq(instruction),argThat(context ->
                "Sensor bench prototype".equals(context.get("Deal details")) &&
                "Embedded team".equals(context.get("Delivery team")) &&
                "Send offline alerts. Contact [redacted] if needed.".equals(context.get("Client requirements"))));
        }
    }
    @MockitoBean GoogleTransport gmail;
    @Autowired GoogleMail google;
    @Autowired GmailService mail;
    private final tools.jackson.databind.ObjectMapper json=new tools.jackson.databind.ObjectMapper();

    private void connect() throws Exception {
        var session=new org.springframework.mock.web.MockHttpSession();
        var response=write(owner,post(root+"/gmail/connect").session(session),"").andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String url=JsonPath.read(response,"$.url");
        assertThat(url).contains("S256","gmail.send","offline").doesNotContain("test-secret");
        String state=url.split("[?&]state=")[1].split("&")[0];
        String callback="/v1/gmail/callback?code=synthetic&state=";
        mvc.perform(actor(owner,get(callback+"bad").session(session))).andExpect(status().isForbidden());
        when(gmail.json(contains("/token"),anyString(),isNull())).thenReturn(json.readTree(
            "{\"scope\":\""+GoogleMail.SEND+"\",\"refresh_token\":\"test-refresh\",\"access_token\":\"test-access\"}"));
        when(gmail.json(contains("userinfo"),isNull(),eq("test-access"))).thenReturn(json.readTree(
            "{\"email\":\"sender@example.test\",\"email_verified\":true}"));
        mvc.perform(actor(owner,get(callback+state).session(session))).andExpect(status().isSeeOther());
        mvc.perform(actor(owner,get(callback+state).session(session))).andExpect(status().isForbidden());
        read(owner,root+"/gmail").andExpect(jsonPath("$.connected").value(true));
        String encrypted=tx.execute(status->{
            workspaces.scopeWorkspace(owner,tenant,false);
            return db.queryForObject("select encrypted_token from gmail_accounts",String.class);
        });
        assertThat(encrypted).doesNotContain("test-refresh");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->google.access(encrypted,"wrong workspace"))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    private String followUp(String recipient) throws Exception {
        var date=create(owner,"fields/leads","""
            {"name":"Next follow-up","type":"DATE","required":false,"options":[]}
            """);
        UUID lead=create(owner,"leads","""
            {"source":"WEBSITE","channel":"EMAIL","provenance":"Synthetic","permissionBasis":"CONSENT_RECORDED",
             "name":"Example","company":"","email":"%s","phone":"","domain":"",
             "customFields":[{"fieldId":"%s","version":1,"value":"2022-01-01"}]}
            """.formatted(recipient,date));
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Please confirm the brief.",15));
        return run(root+"/agents/"+lead,"EMAIL",1,"REVIEW")+"/email";
    }
    private static final String APPROVAL="""
        {"draft":"Approved body","recipient":"client@synthetic-studio.dev","evidence":"Synthetic opt-in confirmed"}
        """;
    @Test void onlyApprovedMailIsSubmittedOnce() throws Exception {
        var path=followUp("client@synthetic-studio.dev");
        read(owner,path).andExpect(jsonPath("$.state").value("UNSENT"));
        write(owner,post(path),APPROVAL).andExpect(status().isConflict());
        connect();
        write(owner,post(path),APPROVAL.replace("client@","wrong@")).andExpect(status().isConflict());
        write(owner,post(path),APPROVAL.replace("Synthetic opt-in confirmed"," ")).andExpect(status().isBadRequest());
        when(gmail.json(contains("messages/send"),anyString(),anyString())).thenReturn(json.readTree("{\"id\":\"simulated\"}"));
        write(owner,post(path),APPROVAL).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACCEPTED"));
        write(owner,post(path),APPROVAL).andExpect(status().isConflict());
        var body=org.mockito.ArgumentCaptor.forClass(String.class);
        verify(gmail,times(1)).json(contains("messages/send"),body.capture(),eq("test-access"));
        var mime=new String(java.util.Base64.getUrlDecoder().decode(json.readTree(body.getValue()).get("raw").asString()),
            java.nio.charset.StandardCharsets.US_ASCII);
        assertThat(mime).contains("To: client@synthetic-studio.dev\r\n","From: sender@example.test\r\n");
        var admin=principal();
        join(admin,Role.ADMIN);
        read(admin,root+"/gmail").andExpect(jsonPath("$.available").value(false));
        write(admin,post(root+"/gmail/connect"),"").andExpect(status().isForbidden());
        write(owner,delete(root+"/gmail"),"").andExpect(status().isNoContent());
        read(owner,root+"/gmail").andExpect(jsonPath("$.connected").value(false));
    }
    @Test void uncertainResultIsNeverRetried() throws Exception {
        connect();
        String path=followUp("client@synthetic-studio.dev");
        when(gmail.json(contains("messages/send"),anyString(),anyString()))
            .thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY));
        write(owner,post(path),APPROVAL).andExpect(jsonPath("$.state").value("UNKNOWN"));
        write(owner,post(path),APPROVAL).andExpect(status().isConflict());
        verify(gmail,times(1)).json(contains("messages/send"),anyString(),anyString());
    }
    @Test void syntheticAddressesCannotBeContacted() throws Exception {
        connect();
        String path=followUp("client@example.test");
        write(owner,post(path),APPROVAL.replace("synthetic-studio.dev","example.test")).andExpect(status().isConflict());
        verify(gmail,never()).json(contains("messages/send"),anyString(),anyString());
    }
    @MockitoBean SpeechRecognizer recognizer;

    @Test void liveVoiceRequiresApprovalAndConsentAndHonorsStop() throws Exception {
        UUID date=create(owner,"fields/leads","""
            {"name":"Next follow-up","type":"DATE","required":false,"options":[]}
            """);
        String path=root+"/agents/"+create(owner,"leads","""
            {"source":"EVENT","channel":"PHONE","provenance":"Synthetic","permissionBasis":"CONSENT_RECORDED",
            "name":"Example","company":"","email":"audio@example.test","phone":"+12025550117","domain":"",
            "customFields":[{"fieldId":"%s","version":1,"value":"2020-01-01"}]}
            """.formatted(date));
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Welcome",5));
        String run=run(path,"VOICE",1,"REVIEW");
        String endpoint=run+"/conversation";
        String turn="{\"pcm\":\""+java.util.Base64.getEncoder().encodeToString(new byte[32000])+"\",\"context\":\"\",\"consent\":true}";
        write(owner,post(endpoint),turn).andExpect(status().isConflict());
        write(owner,post(run),"{\"mode\":\"VOICE\",\"decision\":\"APPROVED\",\"draft\":\"Welcome\"}").andExpect(status().isOk());
        write(owner,post(endpoint),turn.replace("true","false")).andExpect(status().isBadRequest());
        write(owner,post(endpoint),turn.replaceFirst("AAAA","%%%%")).andExpect(status().isBadRequest());
        write(owner,post(endpoint),turn.replaceAll("A{20,}","A")).andExpect(status().isBadRequest());
        write(principal(),post(endpoint),turn).andExpect(status().isNotFound());
        for(String invalid:new String[]{
            "{\"consent\":true}",
            "{\"consent\":true,\"context\":\"\"}",
            turn.replace("\"context\":\"\"","\"context\":\""+"a".repeat(1201)+"\""),
            turn.replaceFirst("A{20,}","A".repeat(640004)),
            turn.replaceFirst("A{20,}=*","A".repeat(12000)+"AA==")
        })write(owner,post(endpoint),invalid).andExpect(status().isBadRequest());
        verifyNoInteractions(recognizer);
        when(recognizer.recognize(any())).thenReturn("","Please stop","Can you build websites?","What is the price?","Can you build an app?").thenThrow(new java.io.IOException());
        when(model.reply(anyString(),anyMap())).thenReturn(new LocalModel.Output("What sort of website do you need?",15))
            .thenReturn(new LocalModel.Output("$900",5)).thenThrow(new java.net.http.HttpTimeoutException("test"));
        when(voice.synthesize(anyString())).thenReturn("UklGRg==");
        write(owner,post(endpoint),turn).andExpect(jsonPath("$.heard").value(""));
        write(owner,post(endpoint),turn).andExpect(jsonPath("$.handoff").value(true));
        verify(model,never()).reply(anyString(),anyMap());
        write(owner,post(endpoint),turn.replace("\"context\":\"\"", "\"context\":\"Guest asked about a restaurant website.\""))
            .andExpect(jsonPath("$.reply").value("What sort of website do you need?"))
            .andExpect(jsonPath("$.wav").value("UklGRg=="));
        write(owner,post(endpoint),turn).andExpect(jsonPath("$.handoff").value(true));
        write(owner,post(endpoint),turn).andExpect(jsonPath("$.reply").value("I need a moment. Could you repeat that in a short sentence?"));
        write(owner,post(endpoint),turn).andExpect(status().isServiceUnavailable());
        verify(voice,times(2)).synthesize(anyString());
    }
}
