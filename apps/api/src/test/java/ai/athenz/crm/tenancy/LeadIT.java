package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.UUID;
import java.util.concurrent.*;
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

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class LeadIT {
    private static final String DRAFT = """
        {"name":"Alex Example","company":"Example Studios","email":"Alex@Example.TEST",
         "phone":"+1 (202) 555-0100","domain":"Example.TEST.","source":"REFERRAL","channel":"EMAIL",
         "provenance":"Synthetic referral","permissionBasis":"DO_NOT_CONTACT"}
        """;
    @Autowired WebApplicationContext context;
    @Autowired WorkspaceService workspaces;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    private MockMvc mvc;
    private Principal owner;
    private Principal other;
    private UUID tenant;
    private UUID outside;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        owner = principal("owner");
        other = principal("other");
        tenant = workspaces.create(owner,"Lead team",UUID.randomUUID(),UUID.randomUUID());
        outside = workspaces.create(other,"Other workspace",UUID.randomUUID(),UUID.randomUUID());
    }

    private static Principal principal(String label) {
        return new Principal("https://issuer.example.test",UUID.randomUUID().toString(),label+"@example.test");
    }

    private MockHttpServletRequestBuilder actor(MockHttpServletRequestBuilder request,Principal principal) {
        return request.with(oidcLogin().idToken(token -> token.issuer(principal.issuer()).subject(principal.subject())
            .claim("email",principal.email()).claim("email_verified",true)));
    }

    private String path(UUID workspace) {
        return "/v1/workspaces/"+workspace+"/leads";
    }

    private ResultActions submit(Principal caller,UUID workspace,UUID key,String body) throws Exception {
        return mvc.perform(actor(post(path(workspace)),caller).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content(body));
    }

    private String created(ResultActions result) throws Exception {
        String json = result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(json,"$.id");
        return UUID.fromString(id).toString();
    }

    @Test void intakePreservesProvenanceAndFlagsVisibleMatches() throws Exception {
        UUID key = UUID.randomUUID();
        String id = created(submit(owner,tenant,key,DRAFT));
        assertThat(created(submit(owner,tenant,key,DRAFT))).isEqualTo(id);
        submit(owner,tenant,key,DRAFT.replace("Alex Example","Different")).andExpect(status().isConflict());
        mvc.perform(actor(get(path(tenant)+"/"+id),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Alex Example"))
            .andExpect(jsonPath("$.email").value("Alex@Example.TEST"))
            .andExpect(jsonPath("$.verification").value("UNVERIFIED"))
            .andExpect(jsonPath("$.source").value("REFERRAL"))
            .andExpect(jsonPath("$.channel").value("EMAIL"))
            .andExpect(jsonPath("$.permissionBasis").value("DO_NOT_CONTACT"))
            .andExpect(jsonPath("$.provenance").value("Synthetic referral"))
            .andExpect(jsonPath("$.possibleDuplicate").value(false));
        var keys = tx.execute(status -> {
            workspaces.scopeWorkspace(owner,tenant,false);
            return db.queryForMap("select email_key,phone_key,domain_key from leads where id=?::uuid",id);
        });
        assertThat(keys).containsEntry("email_key","alex@example.test")
            .containsEntry("phone_key","+12025550100").containsEntry("domain_key","example.test");
        String second = created(submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex@Example.TEST","alex@example.test")));
        assertThat(second).isNotEqualTo(id);
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].possibleDuplicate").value(true))
            .andExpect(jsonPath("$[1].possibleDuplicate").value(true));
    }

    @Test void duplicateFlagChecksEachKeyAndIgnoresBlankRetiredAndHiddenLeads() throws Exception {
        String empty = """
            {"name":"Blank","company":"","email":"","phone":"","domain":"","source":"OTHER","channel":"OTHER",
             "provenance":"Synthetic","permissionBasis":"UNKNOWN"}
            """;
        String blank = created(submit(owner,tenant,UUID.randomUUID(),empty));
        created(submit(owner,tenant,UUID.randomUUID(),empty));
        assertDuplicate(owner,blank,false);
        for (String key : new String[]{"\"email\":\"same@key.test\"","\"phone\":\"+12025550199\"","\"domain\":\"key.test\"","\"company\":\"Key Studio\""}) {
            String field = key.substring(0,key.indexOf(':'));
            String body = empty.replace(field+":\"\"",key);
            String first = created(submit(owner,tenant,UUID.randomUUID(),body));
            assertDuplicate(owner,first,false);
            String second = created(submit(owner,tenant,UUID.randomUUID(),body));
            assertDuplicate(owner,first,true);
            mvc.perform(actor(post(path(tenant)+"/"+second+"/archive"),owner).with(csrf()).contentType("application/json")
                .content("{\"version\":1}")).andExpect(status().isOk());
            assertDuplicate(owner,first,false);
        }
        workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        String email = empty.replace("\"email\":\"\"","\"email\":\"same@key.test\"");
        String theirs = created(submit(other,tenant,UUID.randomUUID(),email));
        assertDuplicate(other,theirs,false);
        assertDuplicate(owner,theirs,true);
    }
    private void assertDuplicate(Principal caller,String lead,boolean expected) throws Exception {
        mvc.perform(actor(get(path(tenant)+"/"+lead),caller)).andExpect(jsonPath("$.possibleDuplicate").value(expected));
    }

    @Test void deniesForgedWorkspaceCursorBodyAndCsrf() throws Exception {
        String id = created(submit(other,outside,UUID.randomUUID(),DRAFT));
        mvc.perform(actor(get(path(outside)),owner).header("X-Tenant-ID",tenant)).andExpect(status().isNotFound());
        mvc.perform(actor(get(path(tenant)+"/"+id),owner)).andExpect(status().isNotFound());
        mvc.perform(actor(get(path(tenant)).param("after",id),owner)).andExpect(status().isBadRequest());
        submit(owner,outside,UUID.randomUUID(),DRAFT).andExpect(status().isNotFound());
        submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("\"name\":","\"verification\":\"VERIFIED\",\"name\":"))
            .andExpect(status().isBadRequest());
        submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("\"name\":","\"tenantId\":\""+outside+"\",\"name\":"))
            .andExpect(status().isBadRequest());
        submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex@Example.TEST","invalid-email"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("email"))
            .andExpect(jsonPath("$.code").value("INVALID_LEAD"));
        mvc.perform(actor(post(path(tenant)),owner).header("Idempotency-Key",UUID.randomUUID())
            .contentType("application/json").content(DRAFT)).andExpect(status().isForbidden());
        mvc.perform(get(path(tenant))).andExpect(status().isUnauthorized());
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest @EnumSource(value=Role.class,names="OWNER",mode=EnumSource.Mode.EXCLUDE)
    void appliesRoleAndRecordScope(Role role) throws Exception {
        String id = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        UUID invitation = workspaces.invite(owner,tenant,other.email(),role,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        if (role.canAccessLeads()) {
            String own = created(submit(other,tenant,UUID.randomUUID(),DRAFT));
            mvc.perform(actor(get(path(tenant)),other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(role==Role.ADMIN ? 2 : 1));
            mvc.perform(actor(get(path(tenant)+"/"+own),other))
                .andExpect(jsonPath("$.possibleDuplicate").value(role==Role.ADMIN));
            mvc.perform(actor(get(path(tenant)+"/"+id),other))
                .andExpect(status().is(role==Role.ADMIN ? 200 : 404));
        } else {
            submit(other,tenant,UUID.randomUUID(),DRAFT).andExpect(status().isForbidden());
            mvc.perform(actor(get(path(tenant)),other)).andExpect(status().isForbidden());
        }
        workspaces.revoke(owner,tenant,invitation,UUID.randomUUID());
        mvc.perform(actor(get(path(tenant)),other)).andExpect(status().isNotFound());
    }

    @Test void pagingAndConcurrentIdempotency() throws Exception {
        UUID key = UUID.randomUUID();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> created(submit(owner,tenant,key,DRAFT)));
            var second = workers.submit(() -> created(submit(owner,tenant,key,DRAFT)));
            assertThat(first.get(30,TimeUnit.SECONDS)).isEqualTo(second.get(30,TimeUnit.SECONDS));
        }
        String cursor = created(submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex Example","Page boundary")));
        for (int i=0; i<24; i++) {
            created(submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex Example","Page "+i)));
        }
        String next = mvc.perform(actor(get(path(tenant)),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(25)).andExpect(jsonPath("$[24].id").value(cursor))
            .andReturn().getResponse().getHeader(Cursors.HEADER);
        mvc.perform(actor(get(path(tenant)).param("after",next),owner)).andExpect(header().doesNotExist(Cursors.HEADER)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Alex Example"));
    }

    @Test void reviewExplainsMatchesWithoutRevealingHiddenCandidates() throws Exception {
        String seed = """
            {"name":"%s","company":"%s","phone":"%s","source":"EVENT","channel":"IN_PERSON",
             "provenance":"Synthetic event","permissionBasis":"UNKNOWN"}
            """;
        String source = created(submit(owner,tenant,UUID.randomUUID(),seed.formatted("Original","Example Studio","+1 202 555 0100")));
        created(submit(owner,tenant,UUID.randomUUID(),seed.formatted("Shared number","Other Company","+12025550100")));
        created(submit(owner,tenant,UUID.randomUUID(),seed.formatted("Company variation","Example Stduio","")));
        created(submit(owner,tenant,UUID.randomUUID(),seed.formatted("Different company","Example Industries","")));
        String foreign = created(submit(other,outside,UUID.randomUUID(),seed.formatted("Foreign","Example Studio","+12025550100")));
        mvc.perform(actor(get(path(tenant)+"/"+source+"/candidates"),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].reason").value("SAME_PHONE"))
            .andExpect(jsonPath("$[1].reason").value("SIMILAR_COMPANY"));
        mvc.perform(actor(get(path(tenant)+"/"+foreign+"/candidates"),owner)).andExpect(status().isNotFound());
        workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        String rep = created(submit(other,tenant,UUID.randomUUID(),seed.formatted("Rep lead","Example Studio","+12025550100")));
        mvc.perform(actor(get(path(tenant)+"/"+source+"/candidates"),other)).andExpect(status().isNotFound());
        mvc.perform(actor(get(path(tenant)+"/"+rep+"/candidates"),other)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    private ResultActions merge(Principal caller,UUID workspace,String source,String survivor,UUID key,String confirmation)
            throws Exception {
        return mvc.perform(actor(post(path(workspace)+"/"+source+"/merge"),caller).with(csrf())
            .header("Idempotency-Key",key).contentType("application/json")
            .content("{\"survivorId\":\""+survivor+"\",\"confirmation\":\""+confirmation+"\"}"));
    }

    @Test void mergeKeepsSurvivorHistoryAndCreationReceipt() throws Exception {
        UUID createKey = UUID.randomUUID();
        String source = created(submit(owner,tenant,createKey,DRAFT));
        String survivor = created(submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex Example","Survivor")));
        String third = created(submit(owner,tenant,UUID.randomUUID(),DRAFT.replace("Alex Example","Third")));
        UUID key = UUID.randomUUID();
        merge(owner,tenant,source,survivor,key,"NO").andExpect(status().isBadRequest());
        merge(owner,tenant,source,source,key,"MERGE").andExpect(status().isBadRequest());
        mvc.perform(actor(post(path(tenant)+"/"+source+"/merge"),owner).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"survivorId\":\""+survivor+"\",\"confirmation\":\"MERGE\"}"))
            .andExpect(status().isForbidden());

        var expected = merge(owner,tenant,source,survivor,key,"MERGE").andExpect(status().isOk())
            .andExpect(jsonPath("$.sourceId").value(source)).andExpect(jsonPath("$.survivorId").value(survivor))
            .andReturn().getResponse().getContentAsString();
        assertThat(merge(owner,tenant,source,survivor,key,"MERGE").andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).isEqualTo(expected);
        merge(owner,tenant,source,third,key,"MERGE").andExpect(status().isConflict());
        merge(owner,tenant,survivor,source,UUID.randomUUID(),"MERGE").andExpect(status().isConflict());
        merge(owner,tenant,survivor,third,UUID.randomUUID(),"MERGE").andExpect(status().isConflict());
        assertThat(created(submit(owner,tenant,createKey,DRAFT))).isEqualTo(source);
        mvc.perform(actor(get(path(tenant)+"/"+source),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.merged").value(true)).andExpect(jsonPath("$.provenance").value("Synthetic referral"))
            .andExpect(jsonPath("$.name").value("Alex Example"));
        mvc.perform(actor(get(path(tenant)+"/"+survivor),owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.merged").value(false)).andExpect(jsonPath("$.name").value("Survivor"));
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(actor(get(path(tenant)+"/"+survivor+"/candidates"),owner))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(third));
    }

    @ParameterizedTest @EnumSource(value=Role.class,names={"OWNER","ADMIN"},mode=EnumSource.Mode.EXCLUDE)
    void mergeDeniesIneligibleAndRevokedMemberships(Role role) throws Exception {
        String source = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        String survivor = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        UUID member = workspaces.invite(owner,tenant,other.email(),role,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        merge(other,tenant,source,survivor,UUID.randomUUID(),"MERGE").andExpect(status().isForbidden());
        workspaces.revoke(owner,tenant,member,UUID.randomUUID());
        merge(other,tenant,source,survivor,UUID.randomUUID(),"MERGE").andExpect(status().isNotFound());
    }

    @Test void mergeRejectsForeignIdsAndSerializesOpposingRequests() throws Exception {
        String source = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        String survivor = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        String foreign = created(submit(other,outside,UUID.randomUUID(),DRAFT));
        merge(owner,tenant,foreign,survivor,UUID.randomUUID(),"MERGE").andExpect(status().isNotFound());
        merge(owner,tenant,source,foreign,UUID.randomUUID(),"MERGE").andExpect(status().isNotFound());
        merge(owner,outside,source,foreign,UUID.randomUUID(),"MERGE").andExpect(status().isNotFound());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> merge(owner,tenant,source,survivor,UUID.randomUUID(),"MERGE")
                .andReturn().getResponse().getStatus());
            var b = workers.submit(() -> merge(owner,tenant,survivor,source,UUID.randomUUID(),"MERGE")
                .andReturn().getResponse().getStatus());
            assertThat(java.util.List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200,409);
        }
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void mergeRollbackLeavesHistoryAndActiveRowsIntact() throws Exception {
        String a = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        String b = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        String c = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        UUID key = UUID.randomUUID();
        UUID admin = workspaces.invite(owner,tenant,other.email(),Role.ADMIN,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        merge(other,tenant,a,b,key,"MERGE").andExpect(status().isOk());
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(other,tenant,true);
            db.update("""
                insert into lead_merges(tenant_id,source_id,survivor_id,actor,request_key,request_id)
                values (?,?::uuid,?::uuid,actor_id(),?,gen_random_uuid())
                """,tenant,c,b,key);
        })).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        mvc.perform(actor(get(path(tenant)+"/"+c),owner)).andExpect(jsonPath("$.merged").value(false));
        workspaces.revoke(owner,tenant,admin,UUID.randomUUID());
        merge(other,tenant,a,b,key,"MERGE").andExpect(status().isNotFound());
        assertThatThrownBy(() -> db.update("delete from lead_merges")).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    private ResultActions edit(Principal caller,UUID workspace,String lead,long version,String name) throws Exception {
        return mvc.perform(actor(patch(path(workspace)+"/"+lead),caller).with(csrf()).contentType("application/json")
            .content("""
                {"version":%d,"name":"%s","company":"North Studio","email":"Alex@Example.TEST","phone":"","domain":""}
                """.formatted(version,name)));
    }

    private ResultActions archive(Principal caller,UUID workspace,String lead,long version) throws Exception {
        return mvc.perform(actor(post(path(workspace)+"/"+lead+"/archive"),caller).with(csrf())
            .contentType("application/json").content("{\"version\":"+version+"}"));
    }

    @Test void lifecyclePreservesIntakeReceiptAndSeparatesArchiveFromMerge() throws Exception {
        UUID key = UUID.randomUUID();
        String lead = created(submit(owner,tenant,key,DRAFT));
        String candidate = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        mvc.perform(actor(patch(path(tenant)+"/"+lead),owner).with(csrf()).contentType("application/json")
            .content("{\"version\":1,\"name\":\"Incomplete\"}")).andExpect(status().isBadRequest());
        edit(owner,tenant,lead,1,"Alex Renamed").andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.name").value("Alex Renamed"))
            .andExpect(jsonPath("$.permissionBasis").value("DO_NOT_CONTACT"))
            .andExpect(jsonPath("$.provenance").value("Synthetic referral"));
        edit(owner,tenant,lead,1,"Stale edit").andExpect(status().isConflict());
        archive(owner,tenant,lead,1).andExpect(status().isConflict());
        archive(owner,tenant,lead,2).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3))
            .andExpect(jsonPath("$.archivedAt").isString()).andExpect(jsonPath("$.merged").value(false));
        edit(owner,tenant,lead,3,"Archived edit").andExpect(status().isConflict());
        assertThat(created(submit(owner,tenant,key,DRAFT))).isEqualTo(lead);
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.contains(candidate)));
        mvc.perform(actor(get(path(tenant)).param("state","ARCHIVED"),owner))
            .andExpect(jsonPath("$[0].id").value(lead)).andExpect(jsonPath("$[0].name").value("Alex Renamed"));
        mvc.perform(actor(get(path(tenant)).param("after",lead),owner)).andExpect(status().isBadRequest());
        mvc.perform(actor(get(path(tenant)+"/"+candidate+"/candidates"),owner)).andExpect(jsonPath("$.length()").value(0));
        merge(owner,tenant,candidate,lead,UUID.randomUUID(),"MERGE").andExpect(status().isConflict());
        merge(owner,tenant,lead,candidate,UUID.randomUUID(),"MERGE").andExpect(status().isConflict());
        mvc.perform(actor(get(path(tenant)).param("limit","101"),owner)).andExpect(status().isBadRequest());
    }

    @Test void lifecycleDoesNotExposeUnassignedOrForeignRowsToRepresentatives() throws Exception {
        workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        String unassignedDraft = DRAFT.strip().replaceFirst("}$",",\"unassigned\":true}");
        String lead = created(submit(owner,tenant,UUID.randomUUID(),unassignedDraft));
        submit(other,tenant,UUID.randomUUID(),unassignedDraft).andExpect(status().isForbidden());
        mvc.perform(actor(get(path(tenant)).param("ownership","UNASSIGNED"),owner)).andExpect(jsonPath("$[0].id").value(lead));
        mvc.perform(actor(get(path(tenant)).param("ownership","UNASSIGNED"),other)).andExpect(jsonPath("$.length()").value(0));
        edit(other,tenant,lead,1,"Hidden edit").andExpect(status().isNotFound());
        archive(other,tenant,lead,1).andExpect(status().isNotFound());
        String foreign = created(submit(other,outside,UUID.randomUUID(),DRAFT));
        archive(owner,tenant,foreign,1).andExpect(status().isNotFound());
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(other,tenant,true);
            assertThat(db.update("update leads set name='Hidden overwrite',version=2")).isZero();
        });
    }

    @Test void versionedWritesSerializeAndMissingAuditContextRollsBack() throws Exception {
        String lead = created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("update leads set name='Without audit',version=version+1 where id=?::uuid",lead);
        })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        mvc.perform(actor(get(path(tenant)+"/"+lead),owner)).andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.name").value("Alex Example"));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> edit(owner,tenant,lead,1,"Version winner").andReturn().getResponse().getStatus());
            var second = pool.submit(() -> archive(owner,tenant,lead,1).andReturn().getResponse().getStatus());
            assertThat(java.util.List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200,409);
        }
        mvc.perform(actor(get(path(tenant)+"/"+lead),owner)).andExpect(jsonPath("$.version").value(2));
    }

    @Test void transferHidesOriginalReceiptUntilVisibilityReturns() throws Exception {
        UUID rep = workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        UUID key = UUID.randomUUID();
        String lead = created(submit(other,tenant,key,DRAFT));
        String access = "/v1/workspaces/"+tenant+"/access/leads/"+lead;
        mvc.perform(actor(put(access),owner).with(csrf()).contentType("application/json")
            .content("{\"ownerId\":null,\"version\":1,\"memberIds\":[]}")).andExpect(status().isOk());
        mvc.perform(actor(get(path(tenant)+"/"+lead),other)).andExpect(status().isNotFound());
        submit(other,tenant,key,DRAFT).andExpect(status().isConflict())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(lead))));
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(actor(put(access),owner).with(csrf()).contentType("application/json")
            .content("{\"ownerId\":\""+rep+"\",\"version\":2,\"memberIds\":[]}")).andExpect(status().isOk());
        assertThat(created(submit(other,tenant,key,DRAFT))).isEqualTo(lead);
    }

    @Test void runtimeRoleCannotReadUnscopedOrBypassAudit() throws Exception {
        created(submit(owner,tenant,UUID.randomUUID(),DRAFT));
        assertThat(db.queryForObject("select count(*) from leads",Integer.class)).isZero();
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(other,outside,false);
            db.queryForObject("select set_config('crm.tenant',?,true)",String.class,tenant.toString());
            assertThat(db.queryForObject("select count(*) from leads",Integer.class)).isZero();
        });
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("""
                insert into leads(tenant_id,owner_id,created_by,request_key,fingerprint,name,source,channel,provenance,permission_basis)
                select tenant_id,owner_id,created_by,gen_random_uuid(),fingerprint,'Forged','OTHER','OTHER','test','UNKNOWN'
                from leads
                """);
        })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        mvc.perform(actor(get(path(tenant)),owner)).andExpect(jsonPath("$.length()").value(1));
        assertThatThrownBy(() -> db.update("delete from lead_audit")).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
