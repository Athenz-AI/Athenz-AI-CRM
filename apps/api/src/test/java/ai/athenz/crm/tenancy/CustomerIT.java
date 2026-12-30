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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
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
class CustomerIT {
    private static final String ACCOUNT = """
        {"name":"Example agency","domain":"Example.TEST.","industry":"Web","location":"Remote","serviceFit":"Site audit"}
        """;
    private static final String CONTACT = """
        {"name":"Alex Example","email":"Alex@Example.TEST","phone":"+1 (202) 555-0100",
         "provenance":"Synthetic referral","accountId":"%s"}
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
        tenant = workspaces.create(owner,"Customer workspace",UUID.randomUUID(),UUID.randomUUID());
        outside = workspaces.create(other,"Other customers",UUID.randomUUID(),UUID.randomUUID());
    }

    @Test void editsArchivesAndReplaysWithoutLosingAccountOrContactHistory() throws Exception {
        UUID key = UUID.randomUUID();
        String account = created(submit(owner,tenant,"accounts",key,ACCOUNT));
        String contact = created(submit(owner,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(account)));
        view("contacts",contact).andExpect(jsonPath("$.accountId").value(account))
            .andExpect(jsonPath("$.email").value("Alex@Example.TEST"))
            .andExpect(jsonPath("$.provenance").value("Synthetic referral"));
        var normalized = tx.execute(status -> {
            workspaces.scopeWorkspace(owner,tenant,false);
            return db.queryForMap("""
                select a.domain_key,c.email_key,c.phone_key from contacts c join accounts a
                  on a.tenant_id=c.tenant_id and a.id=c.account_id where c.tenant_id=? and c.id=?::uuid
                """,tenant,contact);
        });
        assertThat(normalized).containsEntry("domain_key","example.test")
            .containsEntry("email_key","alex@example.test").containsEntry("phone_key","+12025550100");

        change(owner,put(url(tenant,"accounts",account)),withVersion(ACCOUNT.replace("Example agency","Example updated"),1))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        change(owner,post(url(tenant,"accounts",account)+"/archive"),"{\"version\":1}").andExpect(status().isConflict());
        change(owner,post(url(tenant,"accounts",account)+"/archive"),"{\"version\":2}").andExpect(status().isOk())
            .andExpect(jsonPath("$.archivedAt").isNotEmpty()).andExpect(jsonPath("$.version").value(3));
        mvc.perform(actor(get(url(tenant,"accounts")),owner)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(actor(get(url(tenant,"accounts")).param("state","ARCHIVED"),owner))
            .andExpect(jsonPath("$[0].id").value(account));
        assertThat(created(submit(owner,tenant,"accounts",key,ACCOUNT))).isEqualTo(account);
        submit(owner,tenant,"accounts",key,ACCOUNT.replace("Example agency","Replacement")).andExpect(status().isConflict());
        submit(owner,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(account)).andExpect(status().isConflict());

        change(owner,put(url(tenant,"contacts",contact)),withVersion(CONTACT.formatted(account),1))
            .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(account));
        change(owner,post(url(tenant,"contacts",contact)+"/archive"),"{\"version\":2}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        change(owner,put(url(tenant,"contacts",contact)),withVersion(CONTACT.formatted(account),3))
            .andExpect(status().isConflict());
        view("contacts",contact).andExpect(jsonPath("$.archivedAt").isNotEmpty())
            .andExpect(jsonPath("$.accountId").value(account));
    }

    @Test void filtersAndPaginatesOnlyVisibleRecordsAndValidatesInput() throws Exception {
        String assigned = created(submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        String unassigned = created(submit(owner,tenant,"accounts",UUID.randomUUID(),
            "{\"name\":\"Unassigned example\",\"unassigned\":true}"));
        view("accounts",unassigned).andExpect(jsonPath("$.ownerId").isEmpty());
        String next = mvc.perform(actor(get(url(tenant,"accounts")).param("limit","1"),owner))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(unassigned))
            .andReturn().getResponse().getHeader(Cursors.HEADER);
        mvc.perform(actor(get(url(tenant,"accounts")).param("limit","1").param("after",next),owner))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(assigned));
        mvc.perform(actor(get(url(tenant,"accounts")).param("ownership","UNASSIGNED"),owner))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(unassigned));
        mvc.perform(actor(get(url(tenant,"accounts")).param("ownership","UNASSIGNED").param("after",next),owner))
            .andExpect(status().isBadRequest());
        mvc.perform(actor(get(url(tenant,"accounts")).param("state","ARCHIVED").param("after",assigned),owner))
            .andExpect(status().isBadRequest());
        mvc.perform(actor(get(url(tenant,"accounts")).param("limit","101"),owner))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("limit"));
        submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT.replace("Example.TEST.","https://example.test"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("domain"));
        submit(owner,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(assigned).replace("Alex@Example.TEST","alex@"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("email"));
        change(owner,put(url(tenant,"accounts",assigned)),ACCOUNT).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.field").value("version"));
    }

    @Test void refusesForeignLinksHiddenRecordsAndUnauthorizedRequests() throws Exception {
        String foreign = created(submit(other,outside,"accounts",UUID.randomUUID(),ACCOUNT));
        String owned = created(submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        submit(owner,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(foreign)).andExpect(status().isNotFound());
        mvc.perform(actor(get(url(tenant,"accounts")).param("after",foreign),owner)).andExpect(status().isBadRequest());
        change(owner,put(url(tenant,"accounts",foreign)),withVersion(ACCOUNT,1)).andExpect(status().isNotFound());
        mvc.perform(actor(post(url(tenant,"accounts",owned)+"/archive"),owner)
            .contentType("application/json").content("{\"version\":1}")).andExpect(status().isForbidden());

        UUID invitation = workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        mvc.perform(actor(get(url(tenant,"accounts",owned)),other)).andExpect(status().isNotFound());
        submit(other,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(owned)).andExpect(status().isNotFound());
        submit(other,tenant,"accounts",UUID.randomUUID(),"{\"name\":\"Unassigned attempt\",\"unassigned\":true}")
            .andExpect(status().isForbidden());
        UUID ownKey = UUID.randomUUID();
        String own = created(submit(other,tenant,"accounts",ownKey,ACCOUNT));
        created(submit(other,tenant,"contacts",UUID.randomUUID(),CONTACT.formatted(own)));
        workspaces.revoke(owner,tenant,invitation,UUID.randomUUID());
        submit(other,tenant,"accounts",ownKey,ACCOUNT).andExpect(status().isNotFound());
        mvc.perform(actor(get(url(tenant,"accounts",own)),other)).andExpect(status().isNotFound());

        assertThat(db.queryForObject("select count(*) from accounts",Long.class)).isZero();
        assertThat(db.queryForObject("select count(*) from contacts",Long.class)).isZero();
        assertThatThrownBy(() -> db.queryForList("select * from customer_audit")).isInstanceOf(DataAccessException.class);
    }

    @Test void serializesDuplicateCreatesRejectsLostEditsAndRollsBackMissingAuditMetadata() throws Exception {
        UUID key = UUID.randomUUID();
        String account;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> created(submit(owner,tenant,"accounts",key,ACCOUNT)));
            var second = workers.submit(() -> created(submit(owner,tenant,"accounts",key,ACCOUNT)));
            account = first.get(30,TimeUnit.SECONDS);
            assertThat(second.get(30,TimeUnit.SECONDS)).isEqualTo(account);
            var one = workers.submit(() -> editCode(account,"First editor"));
            var two = workers.submit(() -> editCode(account,"Second editor"));
            assertThat(List.of(one.get(30,TimeUnit.SECONDS),two.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("update accounts set name='Rolled back',version=version+1 where tenant_id=? and id=?::uuid",tenant,account);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("request_id");
        view("accounts",account).andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.name").value(org.hamcrest.Matchers.not("Rolled back")));
    }

    @Test void hiddenAccountLinkIsNeitherDisclosedNorErasedByContactOwner() throws Exception {
        workspaces.invite(owner,tenant,other.email(),Role.REP,UUID.randomUUID(),UUID.randomUUID());
        workspaces.accept(other,tenant,UUID.randomUUID(),UUID.randomUUID());
        String privateId = created(submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        String profile = "{\"name\":\"Visible contact\",\"provenance\":\"Synthetic referral\"}";
        String contact = created(submit(other,tenant,"contacts",UUID.randomUUID(),profile));
        String path = url(tenant,"contacts",contact);
        change(owner,put(path),withVersion(CONTACT.formatted(privateId),1)).andExpect(status().isOk());
        mvc.perform(actor(get(url(tenant,"accounts",privateId)),other)).andExpect(status().isNotFound());
        mvc.perform(actor(get(path),other)).andExpect(status().isOk()).andExpect(jsonPath("$.accountId").isEmpty());
        mvc.perform(actor(get(url(tenant,"contacts")),other)).andExpect(jsonPath("$[0].accountId").isEmpty());
        change(other,put(path),withVersion(CONTACT.formatted(privateId),2)).andExpect(status().isNotFound());
        String accessible = created(submit(other,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        change(other,put(path),withVersion(CONTACT.formatted(accessible),2)).andExpect(status().isForbidden());
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(other,tenant,true);
            db.queryForObject("select set_config('crm.request',gen_random_uuid()::text,true)",String.class);
            db.update("update contacts set account_id=null,version=version+1 where tenant_id=? and id=?::uuid",tenant,contact);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("Account link change denied");
        change(other,put(path),withVersion(profile,2)).andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").isEmpty());
        view("contacts",contact).andExpect(jsonPath("$.accountId").value(privateId));
        change(owner,put(path),withVersion(profile,3)).andExpect(status().isOk()).andExpect(jsonPath("$.accountId").isEmpty());
        change(other,put(path),withVersion(CONTACT.formatted(accessible),4)).andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").value(accessible));
    }

    @Test void fractionalVersionCannotAuthorizeAnArchive() throws Exception {
        String id = created(submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        change(owner,post(url(tenant,"accounts",id)+"/archive"),"{\"version\":1.9}")
            .andExpect(status().isBadRequest());
        view("accounts",id).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.archivedAt").isEmpty());
    }

    @Test void competingContactReplaysAndRollbackPreserveOneReceipt() throws Exception {
        String account = created(submit(owner,tenant,"accounts",UUID.randomUUID(),ACCOUNT));
        UUID key = UUID.randomUUID();
        String profile = CONTACT.formatted(account);
        String id;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> created(submit(owner,tenant,"contacts",key,profile)));
            var retry = workers.submit(() -> created(submit(owner,tenant,"contacts",key,profile)));
            id = first.get(30,TimeUnit.SECONDS);
            assertThat(retry.get(30,TimeUnit.SECONDS)).isEqualTo(id);
        }
        submit(owner,tenant,"contacts",key,profile.replace("Alex Example","Changed")).andExpect(status().isConflict());
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            db.update("update contacts set archived_at=now(), version=version+1 where tenant_id=? and id=?::uuid",tenant,id);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("request_id");
        view("contacts",id).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.archivedAt").isEmpty());
        change(owner,put(url(tenant,"contacts",id)),withVersion(profile,1)).andExpect(status().isOk());
        change(owner,post(url(tenant,"contacts",id)+"/archive"),"{\"version\":1}").andExpect(status().isConflict());
        mvc.perform(actor(get(url(tenant,"contacts")),owner)).andExpect(jsonPath("$.length()").value(1));
    }

    private static Principal principal(String label) {
        return new Principal("https://issuer.example.test",UUID.randomUUID().toString(),label+"@example.test");
    }

    private MockHttpServletRequestBuilder actor(MockHttpServletRequestBuilder request,Principal principal) {
        return request.with(oidcLogin().idToken(token -> token.issuer(principal.issuer()).subject(principal.subject())
            .claim("email",principal.email()).claim("email_verified",true)));
    }

    private static String url(UUID tenant,String records) {
        return "/v1/workspaces/"+tenant+"/"+records;
    }

    private static String url(UUID tenant,String records,String id) { return url(tenant,records)+"/"+id; }

    private ResultActions submit(Principal caller,UUID workspace,String records,UUID key,String body) throws Exception {
        return change(caller,post(url(workspace,records)).header("Idempotency-Key",key),body);
    }

    private ResultActions change(Principal caller,MockHttpServletRequestBuilder request,String body) throws Exception {
        return mvc.perform(actor(request,caller).with(csrf()).contentType("application/json").content(body));
    }

    private ResultActions view(String records,String id) throws Exception {
        return mvc.perform(actor(get(url(tenant,records,id)),owner)).andExpect(status().isOk());
    }

    private int editCode(String id,String name) throws Exception {
        return change(owner,put(url(tenant,"accounts",id)),withVersion(ACCOUNT.replace("Example agency",name),1))
            .andReturn().getResponse().getStatus();
    }

    private static String withVersion(String json,int version) {
        return "{\"version\":"+version+","+json.substring(1);
    }

    private static String created(ResultActions result) throws Exception {
        String json = result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(json,"$.id");
        return UUID.fromString(id).toString();
    }
}
