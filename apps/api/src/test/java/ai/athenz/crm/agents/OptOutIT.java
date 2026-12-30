package ai.athenz.crm.agents;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** An opt-out must close every outreach path, for every member, whatever happens to the record afterwards. */
@SpringBootTest(properties={"crm.agents.enabled=true","crm.gmail.sender=sender@example.test",
    "crm.gmail.id=test-client","crm.gmail.secret=test-secret",
    "crm.gmail.key=abababababababababababababababababababababababababababababababab"})
class OptOutIT {
    private static final String EMAIL="client@synthetic-studio.dev";
    private static final String PHONE="+12025550117";
    private static final String OPT_OUT="{\"channel\":\"EMAIL\",\"reason\":\"Asked us to stop\"}";
    private static final String RESTORE="{\"reason\":\"Client called back\",\"evidence\":\"Signed form, 2 January\"}";
    private static final String APPROVAL="""
        {"draft":"Approved body","recipient":"%s","evidence":"Synthetic opt-in confirmed"}
        """.formatted(EMAIL);

    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired AgentService agents;
    @Autowired GoogleMail google;
    @Autowired GmailService mail;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @MockitoBean LocalModel model;
    @MockitoBean LocalVoice voice;
    @MockitoBean SpeechRecognizer recognizer;
    @MockitoBean GoogleTransport gmail;
    private final ObjectMapper json=new ObjectMapper();
    private final Principal owner=new Principal("https://issuer.example.test",randomUUID().toString(),"sender@example.test");
    private MockMvc mvc;
    private UUID tenant;
    private String root;
    private String field;

    @BeforeEach void setup() throws Exception {
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant=workspaces.create(owner,"Opt-out team",randomUUID(),randomUUID());
        root="/v1/workspaces/"+tenant;
        field=create(owner,"fields/leads","{\"name\":\"Next follow-up\",\"type\":\"DATE\",\"required\":false,\"options\":[]}");
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Please confirm the brief.",15));
        when(voice.synthesize(anyString())).thenReturn("UklGRg==");
    }

    private ResultActions read(Principal caller,String path) throws Exception {
        return mvc.perform(actor(caller,get(path)));
    }
    private ResultActions write(Principal caller,MockHttpServletRequestBuilder request,String body) throws Exception {
        return mvc.perform(actor(caller,request).with(csrf()).contentType("application/json").content(body));
    }
    private MockHttpServletRequestBuilder actor(Principal caller,MockHttpServletRequestBuilder request) {
        return request.with(oidcLogin().idToken(token->token.issuer(caller.issuer()).subject(caller.subject())
            .claim("email",caller.email()).claim("email_verified",true)));
    }
    private static String text(ResultActions response,String path) throws Exception {
        return JsonPath.read(response.andReturn().getResponse().getContentAsString(),path).toString();
    }
    private String create(Principal caller,String kind,String body) throws Exception {
        return text(write(caller,post(root+"/"+kind).header("Idempotency-Key",randomUUID()),body).andExpect(status().isCreated()),"$.id");
    }
    private Principal join(Role role) {
        String subject=randomUUID().toString();
        var member=new Principal("https://issuer.example.test",subject,subject+"@example.test");
        workspaces.invite(owner,tenant,member.email(),role,randomUUID(),randomUUID());
        workspaces.accept(member,tenant,randomUUID(),randomUUID());
        return member;
    }
    private String lead(Principal caller,String email,String phone) throws Exception {
        return lead(caller,email,phone,"CONSENT_RECORDED");
    }
    private String lead(Principal caller,String email,String phone,String basis) throws Exception {
        return create(caller,"leads","""
            {"source":"EVENT","channel":"PHONE","provenance":"Synthetic","permissionBasis":"%s",
             "name":"Example","company":"","email":"%s","phone":"%s","domain":"",
             "customFields":[{"fieldId":"%s","version":1,"value":"2020-01-01"}]}
            """.formatted(basis,email,phone,field));
    }
    private ResultActions submit(Principal caller,String lead,String mode) throws Exception {
        long version=Long.parseLong(text(read(caller,root+"/leads/"+lead),"$.version"));
        return write(caller,post(root+"/agents/"+lead).header("Idempotency-Key",randomUUID()),
            "{\"mode\":\"%s\",\"version\":%d,\"delayMinutes\":0}".formatted(mode,version));
    }
    private String review(Principal caller,String lead,String mode) throws Exception {
        String id=text(submit(caller,lead,mode).andExpect(status().isOk()),"$.id");
        for(int i=0;i<60;i++) {
            agents.dispatch();
            if(state(caller,lead,mode).equals("REVIEW")) return root+"/agents/"+lead+"/"+id;
            Thread.sleep(50);
        }
        throw new AssertionError("Draft was not produced");
    }
    private String state(Principal caller,String lead,String mode) throws Exception {
        return text(read(caller,root+"/agents/"+lead+"?mode="+mode),"$[0].status");
    }
    private void approve(Principal caller,String run,String mode) throws Exception {
        write(caller,post(run),"{\"mode\":\"%s\",\"decision\":\"APPROVED\",\"draft\":\"Approved body\"}".formatted(mode)).andExpect(status().isOk());
    }
    private String outreach(String kind,String record) { return root+"/outreach/"+kind+"/"+record; }
    private ResultActions optOut(Principal caller,String kind,String record) throws Exception {
        return write(caller,post(outreach(kind,record)+"/opt-out"),OPT_OUT);
    }
    private void blocked(Principal caller,String lead) throws Exception {
        read(caller,root+"/leads/"+lead).andExpect(jsonPath("$.optedOut").value(true));
        for(String mode:new String[]{"EMAIL","VOICE"}) submit(caller,lead,mode).andExpect(status().isConflict());
    }
    private void open(Principal caller,String lead) throws Exception {
        read(caller,root+"/leads/"+lead).andExpect(jsonPath("$.optedOut").value(false));
    }
    private void connect() {
        when(gmail.json(contains("/token"),anyString(),isNull())).thenReturn(json.readTree(
            "{\"scope\":\""+GoogleMail.SEND+"\",\"refresh_token\":\"test-refresh\",\"access_token\":\"test-access\"}"));
        when(gmail.json(contains("userinfo"),isNull(),eq("test-access"))).thenReturn(json.readTree(
            "{\"email\":\"sender@example.test\",\"email_verified\":true}"));
        when(gmail.json(contains("messages/send"),anyString(),anyString())).thenReturn(json.readTree("{\"id\":\"simulated\"}"));
        mail.store(owner,tenant,google.exchange("synthetic","verifier",mail.binding(owner,tenant)));
    }

    @Test void consentedLeadStopsBeingEligibleOnEveryPathOnceItOptsOut() throws Exception {
        connect();
        String lead=lead(owner,EMAIL,PHONE);
        open(owner,lead);
        String email=review(owner,lead,"EMAIL"),call=review(owner,lead,"VOICE");
        approve(owner,call,"VOICE");
        write(owner,post(call+"/voice"),"").andExpect(status().isOk());
        optOut(owner,"leads",lead).andExpect(status().isOk()).andExpect(jsonPath("$.optedOut").value(true))
            .andExpect(jsonPath("$.cancelledRuns").value(2)).andExpect(jsonPath("$.inFlight").value(0));
        blocked(owner,lead);
        assertThat(state(owner,lead,"EMAIL")).isEqualTo("CANCELLED");
        assertThat(state(owner,lead,"VOICE")).isEqualTo("CANCELLED");
        write(owner,post(email),"{\"mode\":\"EMAIL\",\"decision\":\"APPROVED\",\"draft\":\"Approved body\"}").andExpect(status().isConflict());
        write(owner,post(call+"/voice"),"").andExpect(status().isConflict());
        String turn="{\"pcm\":\""+Base64.getEncoder().encodeToString(new byte[32000])+"\",\"context\":\"\",\"consent\":true}";
        write(owner,post(call+"/conversation"),turn).andExpect(status().isConflict());
        write(owner,post(email+"/email"),APPROVAL).andExpect(status().isConflict());
        verifyNoInteractions(recognizer);
        verify(gmail,never()).json(contains("messages/send"),anyString(),anyString());
        submit(owner,lead,"ENQUIRY").andExpect(status().isOk());
        // Repeating an opt-out is harmless.
        optOut(owner,"leads",lead).andExpect(jsonPath("$.cancelledRuns").value(0));
    }

    @Test void cancelsEveryMembersActiveOutreachIncludingRunningWork() throws Exception {
        var rep=join(Role.REP);
        String shared=lead(owner,EMAIL,PHONE);
        // The representative's own record has the same phone, so it may not be hidden from the opt-out.
        String mine=lead(rep,"other@synthetic-studio.dev",PHONE);
        write(rep,post(root+"/leads/"+mine+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        String unrelated=lead(rep,"unrelated@synthetic-studio.dev","+12025550118");
        review(rep,unrelated,"EMAIL");
        write(owner,put(root+"/access/leads/"+shared),"{\"ownerId\":\"%s\",\"version\":1,\"memberIds\":[\"%s\"]}"
            .formatted(member(owner),member(rep))).andExpect(status().isOk());
        review(rep,shared,"VOICE");
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            assertThat(state(owner,shared,"EMAIL")).isEqualTo("RUNNING");
            optOut(rep,"leads",mine).andExpect(jsonPath("$.cancelledRuns").value(2));
            return new LocalModel.Output("Late draft",10);
        });
        submit(owner,shared,"EMAIL").andExpect(status().isOk());
        for(int i=0;i<60&&!state(owner,shared,"EMAIL").equals("CANCELLED");i++) { agents.dispatch(); Thread.sleep(50); }
        read(owner,root+"/agents/"+shared+"?mode=EMAIL").andExpect(jsonPath("$[0].status").value("CANCELLED"))
            .andExpect(jsonPath("$[0].draft").value(""));
        assertThat(state(rep,shared,"VOICE")).isEqualTo("CANCELLED");
        assertThat(state(rep,unrelated,"EMAIL")).isEqualTo("REVIEW");
        open(rep,unrelated);
    }
    private String member(Principal user) throws Exception {
        return text(read(owner,root+"/members?q="+user.email()),"$[0].id");
    }

    @Test void survivesRecreationArchiveEditMergeAndConversion() throws Exception {
        String first=lead(owner,EMAIL,PHONE);
        optOut(owner,"leads",first).andExpect(status().isOk());
        write(owner,post(root+"/leads/"+first+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        blocked(owner,lead(owner,"CLIENT@Synthetic-Studio.DEV",""));
        blocked(owner,lead(owner,"","+1 (202) 555-0117"));

        // Replacing both addresses does not turn an opted-out person into a new one.
        String edited=lead(owner,"before@synthetic-studio.dev","+12025550120");
        optOut(owner,"leads",edited).andExpect(status().isOk());
        write(owner,patch(root+"/leads/"+edited),"""
            {"version":1,"name":"Example","company":"","email":"after@synthetic-studio.dev","phone":"+12025550121","domain":""}
            """).andExpect(status().isOk());
        blocked(owner,edited);
        blocked(owner,lead(owner,"before@synthetic-studio.dev",""));

        String source=lead(owner,"source@synthetic-studio.dev","+12025550122");
        String survivor=lead(owner,"survivor@synthetic-studio.dev","+12025550123");
        optOut(owner,"leads",source).andExpect(status().isOk());
        open(owner,survivor);
        write(owner,post(root+"/leads/"+source+"/merge").header("Idempotency-Key",randomUUID()),
            "{\"survivorId\":\"%s\",\"confirmation\":\"MERGE\"}".formatted(survivor)).andExpect(status().isOk());
        blocked(owner,survivor);

        String converted=lead(owner,"converted@synthetic-studio.dev","+12025550124");
        String contact=convert(converted);
        read(owner,root+"/contacts/"+contact).andExpect(jsonPath("$.optedOut").value(false));
        optOut(owner,"leads",converted).andExpect(status().isOk());
        read(owner,root+"/contacts/"+contact).andExpect(jsonPath("$.optedOut").value(true));

        String other=lead(owner,"linked@synthetic-studio.dev","+12025550125");
        String linked=convert(other);
        optOut(owner,"contacts",linked).andExpect(status().isOk());
        read(owner,root+"/leads/"+other).andExpect(jsonPath("$.optedOut").value(true));
        read(owner,root+"/contacts?state=ALL").andExpect(jsonPath("$[0].optedOut").value(true));
    }
    private String convert(String lead) throws Exception {
        String pipeline=text(read(owner,root+"/pipelines"),"$[0].id");
        write(owner,post(root+"/leads/"+lead+"/qualification"),"{\"version\":1}").andExpect(status().isOk());
        return text(write(owner,post(root+"/leads/"+lead+"/conversion").header("Idempotency-Key",randomUUID()),
            "{\"version\":2,\"pipelineId\":\"%s\",\"dealTitle\":\"Pilot\"}".formatted(pipeline)).andExpect(status().isCreated()),"$.contactId");
    }

    @Test void archivedRefusalStillBlocksTheSameAddress() throws Exception {
        String refused=lead(owner,EMAIL,PHONE,"DO_NOT_CONTACT");
        write(owner,post(root+"/leads/"+refused+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        String again=lead(owner,EMAIL,PHONE);
        for(String mode:new String[]{"EMAIL","VOICE"}) submit(owner,again,mode).andExpect(status().isConflict());
    }

    @Test void doNotContactIsAnOptOutThatPermissionChangesCannotLift() throws Exception {
        String refused=lead(owner,EMAIL,PHONE,"DO_NOT_CONTACT");
        blocked(owner,refused);
        blocked(owner,lead(owner,EMAIL,""));
        String basis="{\"version\":1,\"permissionBasis\":\"CONSENT_RECORDED\",\"evidence\":\"Web form, 1 January\"}";
        String path=root+"/leads/"+refused+"/permission";
        write(owner,patch(path),basis.replace("Web form, 1 January"," ")).andExpect(status().isBadRequest());
        write(owner,patch(path),basis.replace("CONSENT_RECORDED","ANY")).andExpect(status().isBadRequest());
        write(owner,patch(path),basis.replace(":1,",":3,")).andExpect(status().isConflict());
        write(owner,patch(path),basis).andExpect(status().isOk()).andExpect(jsonPath("$.permissionBasis").value("CONSENT_RECORDED"))
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.optedOut").value(true));
        write(owner,patch(path),basis).andExpect(status().isConflict());
        blocked(owner,refused);

        String willing=lead(owner,"willing@synthetic-studio.dev","+12025550130");
        String run=review(owner,willing,"EMAIL");
        write(owner,patch(root+"/leads/"+willing+"/permission"),basis.replace("CONSENT_RECORDED","DO_NOT_CONTACT")).andExpect(status().isOk());
        assertThat(state(owner,willing,"EMAIL")).isEqualTo("CANCELLED");
        write(owner,post(run),"{\"mode\":\"EMAIL\",\"decision\":\"APPROVED\",\"draft\":\"x\"}").andExpect(status().isConflict());
        blocked(owner,willing);
    }

    @Test void onlyOwnersAndAdminsLiftWithReasonAndNewEvidence() throws Exception {
        var rep=join(Role.REP);
        var admin=join(Role.ADMIN);
        String lead=lead(rep,EMAIL,PHONE);
        write(admin,post(outreach("leads",lead)+"/restore"),RESTORE).andExpect(status().isConflict());
        optOut(rep,"leads",lead).andExpect(status().isOk());
        write(rep,post(outreach("leads",lead)+"/restore"),RESTORE).andExpect(status().isForbidden());
        read(rep,outreach("leads",lead)).andExpect(status().isForbidden());
        blocked(rep,lead);
        for(String invalid:new String[]{RESTORE.replace("Client called back"," "),RESTORE.replace("Signed form, 2 January","short"),"{}"})
            write(admin,post(outreach("leads",lead)+"/restore"),invalid).andExpect(status().isBadRequest());
        write(admin,post(outreach("leads",lead)+"/restore"),RESTORE).andExpect(status().isOk()).andExpect(jsonPath("$.optedOut").value(false));
        submit(rep,lead,"EMAIL").andExpect(status().isOk());
        read(admin,outreach("leads",lead)).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].operation").value("RESTORED")).andExpect(jsonPath("$[0].evidence").value("Signed form, 2 January"))
            .andExpect(jsonPath("$[1].operation").value("OPTED_OUT")).andExpect(jsonPath("$[1].reason").value("Asked us to stop"))
            .andExpect(jsonPath("$[1].channel").value("EMAIL")).andExpect(jsonPath("$[1].actor").value(rep.email()));
        optOut(rep,"leads",lead).andExpect(status().isOk());
        blocked(rep,lead);
    }

    @ParameterizedTest @ValueSource(strings={"READ_ONLY","DELIVERY","REP"})
    void hiddenRecordsAndIneligibleRolesCannotRecordOrDiscover(String role) throws Exception {
        String lead=lead(owner,EMAIL,PHONE);
        var member=join(Role.valueOf(role));
        optOut(member,"leads",lead).andExpect(role.equals("REP")?status().isNotFound():status().isForbidden());
        open(owner,lead);
        mvc.perform(actor(owner,post(outreach("leads",lead)+"/opt-out")).contentType("application/json").content(OPT_OUT)).andExpect(status().isForbidden());
        for(String invalid:new String[]{"{}",OPT_OUT.replace("EMAIL","FAX"),OPT_OUT.replace("Asked us to stop"," "),OPT_OUT.replace("Asked us to stop","a".repeat(501))})
            write(owner,post(outreach("leads",lead)+"/opt-out"),invalid).andExpect(status().isBadRequest());
        optOut(owner,"accounts",lead).andExpect(status().isNotFound());
        optOut(owner,"contacts",lead).andExpect(status().isNotFound());
    }

    @Test void anotherWorkspaceIsUnaffectedAndLearnsNothing() throws Exception {
        String lead=lead(owner,EMAIL,PHONE);
        optOut(owner,"leads",lead).andExpect(status().isOk());
        String first=root;
        var outsider=new Principal("https://issuer.example.test",randomUUID().toString(),"outsider@example.test");
        UUID outside=workspaces.create(outsider,"Other",randomUUID(),randomUUID());
        optOut(outsider,"leads",lead).andExpect(status().isNotFound());
        read(outsider,outreach("leads",lead)).andExpect(status().isNotFound());
        root="/v1/workspaces/"+outside;
        read(outsider,outreach("leads",lead)).andExpect(status().isNotFound());
        field=create(outsider,"fields/leads","{\"name\":\"Next follow-up\",\"type\":\"DATE\",\"required\":false,\"options\":[]}");
        String theirs=lead(outsider,EMAIL,PHONE);
        open(outsider,theirs);
        review(outsider,theirs,"EMAIL");
        root=first;
        // The runtime role sees neither suppressed addresses nor another workspace's events.
        tx.executeWithoutResult(status->{
            workspaces.scopeWorkspace(outsider,outside,false);
            assertThat(db.queryForObject("select count(*) from outreach_events",Integer.class)).isZero();
        });
        for(String denied:new String[]{"select * from outreach_suppressions","delete from outreach_events",
            "update outreach_events set reason='x'","select * from outreach_keys('leads','"+lead+"')"})
            assertThatThrownBy(()->tx.executeWithoutResult(status->{
                workspaces.scopeWorkspace(owner,tenant,false);
                db.execute(denied);
            })).hasRootCauseMessage("ERROR: permission denied for "+(denied.contains("keys")?"function outreach_keys":
                "table "+(denied.contains("suppressions")?"outreach_suppressions":"outreach_events")));
    }

    @Test void runtimeRepCannotForgeARestoreOrAnotherActor() throws Exception {
        var rep=join(Role.REP);
        String lead=lead(rep,EMAIL,PHONE);
        optOut(rep,"leads",lead).andExpect(status().isOk());
        for(String actor:new String[]{"actor_id()","(select created_by from leads where id='"+lead+"')"})
            assertThatThrownBy(()->tx.executeWithoutResult(status->{
                workspaces.scopeWorkspace(rep,tenant,true);
                db.execute("""
                    insert into outreach_events(tenant_id,operation,lead_id,reason,evidence,actor,request_id)
                    values (workspace_id(),'RESTORED','%s','Forged','Forged evidence',%s,gen_random_uuid())
                    """.formatted(lead,actor));
            })).hasRootCauseInstanceOf(java.sql.SQLException.class);
        blocked(rep,lead);
    }

    @Test void optOutBeforeTheProviderCallPreventsTheSend() throws Exception {
        connect();
        String lead=lead(owner,EMAIL,PHONE);
        String run=review(owner,lead,"EMAIL");
        // Google's token exchange happens after the first check and before the message is reserved.
        when(gmail.json(contains("/token"),anyString(),isNull())).thenAnswer(call->{
            optOut(owner,"leads",lead).andExpect(status().isOk());
            return json.readTree("{\"access_token\":\"test-access\"}");
        });
        write(owner,post(run+"/email"),APPROVAL).andExpect(status().isConflict());
        verify(gmail,never()).json(contains("messages/send"),anyString(),anyString());
    }

    @Test void reservedMessageIsCancelledByAnOptOut() throws Exception {
        connect();
        String lead=lead(owner,EMAIL,PHONE);
        String run=review(owner,lead,"EMAIL");
        String id=run.substring(run.lastIndexOf('/')+1);
        tx.executeWithoutResult(status->{
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("""
                insert into gmail_delivery(tenant_id,run_id,lead_id,follow_up,recipient,sender,evidence)
                values(?,?::uuid,?::uuid,'2020-01-01',?,'sender@example.test','Synthetic opt-in')
                """,tenant,id,lead,EMAIL);
        });
        optOut(owner,"leads",lead).andExpect(jsonPath("$.inFlight").value(0)).andExpect(jsonPath("$.cancelledRuns").value(1));
        read(owner,run+"/email").andExpect(jsonPath("$.state").value("CANCELLED"));
    }

    @Test void optOutDuringTheProviderCallIsReportedAndStopsTheNextMessage() throws Exception {
        connect();
        String lead=lead(owner,EMAIL,PHONE);
        String run=review(owner,lead,"EMAIL");
        when(gmail.json(contains("messages/send"),anyString(),anyString())).thenAnswer(call->{
            optOut(owner,"leads",lead).andExpect(jsonPath("$.inFlight").value(1));
            return json.readTree("{\"id\":\"simulated\"}");
        });
        write(owner,post(run+"/email"),APPROVAL).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACCEPTED"));
        read(owner,run+"/email").andExpect(jsonPath("$.state").value("ACCEPTED"));
        blocked(owner,lead);
        write(owner,post(run+"/email"),APPROVAL).andExpect(status().isConflict());
        verify(gmail,times(1)).json(contains("messages/send"),anyString(),anyString());
    }

    @Test void spokenOptOutStopsTheAssistantAndPromptsTheHost() throws Exception {
        String lead=lead(owner,EMAIL,PHONE);
        String call=review(owner,lead,"VOICE");
        approve(owner,call,"VOICE");
        String turn="{\"pcm\":\""+Base64.getEncoder().encodeToString(new byte[32000])+"\",\"context\":\"\",\"consent\":true}";
        String[] phrases={"Please don't call me again","Take me off your list","I want to opt out","Stop emailing me",
            "Unsubscribe","Don\u2019t contact me"};
        when(recognizer.recognize(any())).thenReturn("Can I speak to a human?",phrases);
        write(owner,post(call+"/conversation"),turn).andExpect(jsonPath("$.handoff").value(true)).andExpect(jsonPath("$.optOut").value(false));
        for(String phrase:phrases) write(owner,post(call+"/conversation"),turn).andExpect(jsonPath("$.heard").value(phrase))
            .andExpect(jsonPath("$.handoff").value(true)).andExpect(jsonPath("$.optOut").value(true)).andExpect(jsonPath("$.wav").value(""));
        verify(model,never()).reply(anyString(),anyMap());
        // Detection only prompts. The host saves the opt-out.
        open(owner,lead);
    }
}
