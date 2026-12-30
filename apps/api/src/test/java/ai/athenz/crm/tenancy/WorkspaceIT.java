package ai.athenz.crm.tenancy;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties="spring.datasource.hikari.maximum-pool-size=1")
class WorkspaceIT {
    @Autowired WorkspaceService service;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired WebApplicationContext context;
    MockMvc http;
    Principal a = synthetic();
    Principal b = synthetic();
    UUID tenant;
    UUID other;

    Principal synthetic() {
        String id = randomUUID().toString();
        return new Principal("https://issuer.example.test",id,id+"@example.test");
    }

    @BeforeEach void setup() {
        http = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(ai.athenz.crm.HttpBoundary.class)).apply(springSecurity()).build();
        tenant = service.create(a,"North",randomUUID(),randomUUID());
        other = service.create(b,"South",randomUUID(),randomUUID());
    }

    RequestPostProcessor login(Principal p,boolean verified) {
        return oidcLogin().idToken(t -> t.issuer(p.issuer()).subject(p.subject())
            .claim("email",p.email()).claim("email_verified",verified));
    }

    @Test void sessionAndForgery() throws Exception {
        String url = "/v1/workspaces/"+other+"/members";
        http.perform(get("/v1/session")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.request_id").isString()).andExpect(header().exists("X-Request-ID"));
        http.perform(get("/v1/session").with(login(a,false))).andExpect(status().isForbidden());
        http.perform(get("/v1/session").with(login(a,true)).header("X-Tenant-Id",other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.workspaces.length()").value(1))
            .andExpect(jsonPath("$.workspaces[0].id").value(tenant.toString())).andExpect(jsonPath("$.csrf").isNotEmpty());
        http.perform(get(url).param("q",b.email()).with(login(a,true)).header("X-Tenant-Id",tenant))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        http.perform(post(url).with(login(a,true)).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        http.perform(post(url).with(login(a,true)).with(csrf()).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content("{\"email\":\"x@example.test\",\"role\":1}"))
            .andExpect(status().isBadRequest());
        http.perform(post(url).with(login(a,true)).with(csrf()).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content("{\"email\":\"x@example.test\",\"role\":\"REP\"}"))
            .andExpect(status().isNotFound());
        http.perform(post("/v1/workspaces").with(login(a,true)).with(csrf()).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content("{\"name\":\"evil\",\"tenant_id\":\""+other+"\"}"))
            .andExpect(status().isBadRequest());
        UUID foreign = service.members(b,other,"",null).getFirst().id();
        http.perform(delete("/v1/workspaces/"+tenant+"/members/"+foreign).with(login(a,true)).with(csrf()))
            .andExpect(status().isNotFound());
        assertThat(service.members(b,other,"",null)).hasSize(1);
    }

    @ParameterizedTest @EnumSource(value=Role.class, names="OWNER", mode=EnumSource.Mode.EXCLUDE)
    void invitationLifecycle(Role role) throws Exception {
        UUID key = randomUUID();
        UUID id = service.invite(a,tenant,b.email(),role,key,randomUUID());
        assertThat(service.invite(a,tenant,b.email(),role,key,randomUUID())).isEqualTo(id);
        assertThatThrownBy(() -> service.invite(a,tenant,"new@example.test",role,key,randomUUID()))
            .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.accept(synthetic(),tenant,randomUUID(),randomUUID()))
            .isInstanceOf(ResponseStatusException.class);
        UUID acceptKey = randomUUID();
        assertThat(service.accept(b,tenant,acceptKey,randomUUID())).isEqualTo(id);
        assertThat(service.accept(b,tenant,acceptKey,randomUUID())).isEqualTo(id);
        assertThat(service.list(b,null,null)).hasSize(2);
        String path = "/v1/workspaces/"+tenant+"/members";
        http.perform(get(path).with(login(b,true))).andExpect(status().is(role==Role.ADMIN ? 200 : 403));
        if (role == Role.ADMIN) {
            assertThatThrownBy(() -> service.invite(b,tenant,"admin@example.test",Role.ADMIN,randomUUID(),randomUUID()))
                .isInstanceOf(ResponseStatusException.class);
        }
        Runnable delayedRead = () -> service.members(b,tenant,"",null);
        service.revoke(a,tenant,id,randomUUID());
        assertThatThrownBy(() -> CompletableFuture.runAsync(delayedRead).join()).hasCauseInstanceOf(ResponseStatusException.class);
        http.perform(get(path).with(login(b,true))).andExpect(status().isNotFound());
        assertThatThrownBy(() -> service.accept(b,tenant,acceptKey,randomUUID())).isInstanceOf(ResponseStatusException.class);
        assertThat(service.list(b,null,null)).hasSize(1);
    }

    @Test void revokedInviteAndOwnerProtection() {
        UUID id = service.invite(a,tenant,b.email(),Role.REP,randomUUID(),randomUUID());
        service.revoke(a,tenant,id,randomUUID());
        assertThatThrownBy(() -> service.accept(b,tenant,randomUUID(),randomUUID())).isInstanceOf(ResponseStatusException.class);
        UUID owner = service.members(a,tenant,"",null).getFirst().id();
        assertThatThrownBy(() -> service.revoke(a,tenant,owner,randomUUID())).isInstanceOf(ResponseStatusException.class);
    }

    void scope() {
        db.queryForObject("select set_config('crm.issuer',?,true)",String.class,a.issuer());
        db.queryForObject("select set_config('crm.subject',?,true)",String.class,a.subject());
        db.queryForObject("select set_config('crm.actor',id::text,true) from identities",String.class);
        db.queryForObject("select set_config('crm.tenant',?,true)",String.class,tenant.toString());
    }

    @Test void forcedIsolationAndRollback() {
        assertThat(db.queryForObject("""
            select current_user='crm_app' and not rolsuper and not rolbypassrls
            and not pg_has_role(current_user,'crm_migrator','MEMBER')
            from pg_roles where rolname=current_user
            """,Boolean.class)).isTrue();
        assertThat(db.queryForObject("select count(*) from members",Integer.class)).isZero();
        assertThatThrownBy(() -> db.update("insert into members(tenant_id,email,status,role,expires_at) values (?,'x','INVITED','REP',now())",tenant))
            .isInstanceOf(DataAccessException.class);
        UUID foreign = service.members(b,other,"",null).getFirst().id();
        tx.executeWithoutResult(s -> {
            scope();
            assertThat(db.queryForObject("select count(*) from members",Integer.class)).isOne();
            assertThat(db.update("update members set status='REVOKED' where tenant_id=?",other)).isZero();
            assertThat(db.queryForObject("select count(*) from members where email=?",Integer.class,b.email())).isZero();
            assertThat(db.update("update members set status='REVOKED'")).isZero();
            db.queryForObject("select set_config('crm.tenant',?,true)",String.class,other.toString());
            assertThat(db.queryForObject("select count(*) from members",Integer.class)).isZero();
            s.setRollbackOnly();
        });
        assertThat(db.queryForObject("select count(*) from members",Integer.class)).isZero();
        assertThat(service.members(a,tenant,"",null)).hasSize(1);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            scope();
            db.update("insert into audit_log(tenant_id,actor,operation,member_id,changed_fields,request_id) values (?,actor_id(),'bad',?,'{}',?)",tenant,foreign,randomUUID());
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            scope();
            db.queryForObject("select set_config('crm.tenant',?,true)",String.class,other.toString());
            db.update("insert into audit_log(tenant_id,actor,operation,member_id,changed_fields,request_id) values (?,actor_id(),'bad',?,'{}',?)",other,foreign,randomUUID());
        })).isInstanceOf(DataAccessException.class).hasRootCauseMessage("ERROR: new row violates row-level security policy \"active_actor\" for table \"audit_log\"");
        assertThatThrownBy(() -> db.update("delete from audit_log")).isInstanceOf(DataAccessException.class);
    }

    @Test void rollbackAndExpiry() {
        tx.executeWithoutResult(s -> {
            service.invite(a,tenant,b.email(),Role.ADMIN,randomUUID(),randomUUID());
            s.setRollbackOnly();
        });
        assertThat(service.members(a,tenant,b.email(),null)).isEmpty();
        tx.executeWithoutResult(s -> {
            scope();
            db.update("""
                insert into members(tenant_id,email,role,status,expires_at)
                values (?,?,'REP','INVITED',now()-interval '1 minute')
                """,tenant,b.email());
            db.update("""
                insert into audit_log(tenant_id,actor,operation,member_id,changed_fields,request_id)
                select tenant_id,actor_id(),'member.invited',id,'{role,status}',? from members where email=?
                """,randomUUID(),b.email());
        });
        assertThat(service.members(a,tenant,b.email(),null).getFirst().status()).isEqualTo("EXPIRED");
        assertThatThrownBy(() -> service.accept(b,tenant,randomUUID(),randomUUID())).isInstanceOf(ResponseStatusException.class);
    }

    @Test void successfulHttpMutationsAndConflict() throws Exception {
        var key = randomUUID();
        String path = "/v1/workspaces/"+tenant;
        http.perform(post("/v1/workspaces").with(login(a,true)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"name\":\"API\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").isString());
        http.perform(post("/v1/workspaces").with(login(a,true)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"name\":\"Changed\"}"))
            .andExpect(status().isConflict());
        http.perform(post(path+"/members").with(login(a,true)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"email\":\""+b.email()+"\",\"role\":\"REP\"}"))
            .andExpect(status().isOk());
        http.perform(post(path+"/accept").with(login(b,true)).with(csrf()).header("Idempotency-Key",key)
            .contentType("application/json").content("{}")).andExpect(status().isOk());
        http.perform(post(path+"/members").with(login(a,true)).with(csrf()).header("Idempotency-Key",randomUUID())
            .contentType("application/json").content("{\"email\":\""+b.email()+"\",\"role\":\"REP\"}"))
            .andExpect(status().isConflict());
        http.perform(get("/v1/workspaces/invalid/members").with(login(a,true))).andExpect(status().isBadRequest());
        http.perform(post(path+"/accept").with(login(a,true)).with(csrf()).content("x".repeat(16385)))
            .andExpect(status().is(413));
    }

    @Test void rawAdminCannotGrantOrRemoveAdmin() {
        service.invite(a,tenant,b.email(),Role.ADMIN,randomUUID(),randomUUID());
        UUID admin = service.accept(b,tenant,randomUUID(),randomUUID());
        UUID peer = service.invite(a,tenant,"peer@example.test",Role.ADMIN,randomUUID(),randomUUID());
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            service.members(b,tenant,"",null);
            db.update("""
                insert into members(tenant_id,email,role,status,expires_at)
                values (?,'third@example.test','ADMIN','INVITED',now()+interval '1 hour')
                """,tenant);
        })).isInstanceOf(DataAccessException.class).hasRootCauseMessage(
                "ERROR: new row violates row-level security policy \"grant_admin\" for table \"members\"");
        tx.executeWithoutResult(s -> {
            service.members(b,tenant,"",null);
            assertThat(db.update("update members set status='REVOKED' where id in (?,?)",peer,admin)).isZero();
        });
        assertThat(service.members(a,tenant,"",null)).hasSize(3);
    }

    @ParameterizedTest @EnumSource(Role.class)
    void mutationPolicyOverHttp(Role callerRole) throws Exception {
        Principal caller = callerRole == Role.OWNER ? a : b;
        if (caller != a) {
            service.invite(a,tenant,b.email(),callerRole,randomUUID(),randomUUID());
            service.accept(b,tenant,randomUUID(),randomUUID());
        }
        String url = "/v1/workspaces/"+tenant+"/members";
        UUID owner = service.members(a,tenant,a.email(),null).getFirst().id();
        for (Role target : Role.values()) {
            boolean permitted = target != Role.OWNER && (callerRole == Role.OWNER ||
                    (callerRole == Role.ADMIN && target != Role.ADMIN));
            String email = synthetic().email();
            http.perform(post(url).with(login(caller,true)).with(csrf()).header("Idempotency-Key",randomUUID())
                .contentType("application/json").content("{\"email\":\""+email+"\",\"role\":\""+target+"\"}"))
                .andExpect(status().is(permitted ? 200 : 403));
            var result = service.members(a,tenant,email,null);
            assertThat(result).hasSize(permitted ? 1 : 0);
            UUID id = target == Role.OWNER ? owner : permitted ? result.getFirst().id()
                    : service.invite(a,tenant,email,target,randomUUID(),randomUUID());
            http.perform(delete(url+"/"+id).with(login(caller,true)).with(csrf()))
                .andExpect(status().is(permitted ? 204 : 403));
            if (target != Role.OWNER) assertThat(service.members(a,tenant,email,null)).hasSize(permitted ? 0 : 1);
        }
    }

    @Test void boundedPagesNeverIncludeForeignRows() throws Exception {
        // Paging needs more people than the starting limit allows, so raise it the way an operator does.
        try (var connection = java.sql.DriverManager.getConnection(System.getenv("DB_URL"),"crm_migrator",System.getenv("MIGRATION_PASSWORD"));
             var sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            sql.execute("select set_config('crm.tenant','"+tenant+"',true)");
            sql.execute("alter table workspaces disable trigger user");
            sql.execute("create policy raise_limit on workspaces to crm_migrator using (tenant_id=workspace_id())");
            assertThat(sql.executeUpdate("update workspaces set member_limit=200 where tenant_id='"+tenant+"'")).isEqualTo(1);
            sql.execute("drop policy raise_limit on workspaces");
            sql.execute("alter table workspaces enable trigger user");
            connection.commit();
        }
        for (int i=0;i<100;i++) {
            service.invite(a,tenant,synthetic().email(),Role.REP,randomUUID(),randomUUID());
            service.create(a,"Page "+i,randomUUID(),randomUUID());
        }
        var page = service.members(a,tenant,"",null);
        assertThat(page).hasSize(100);
        var rest = service.members(a,tenant,"",page.getLast().id());
        assertThat(rest).hasSize(1).doesNotContainAnyElementsOf(page);
        var first = service.list(a,null,null);
        assertThat(first).hasSize(100);
        var last = service.list(a,first.getLast().id(),null);
        assertThat(last).hasSize(1).doesNotContainAnyElementsOf(first);
        assertThat(service.list(a,null,last.getFirst().id())).isEqualTo(last);
        assertThat(service.list(a,null,other)).noneMatch(w -> w.id().equals(other));
        http.perform(get("/v1/session").param("after",other.toString()).param("focus",tenant.toString())
                .with(login(a,true))).andExpect(status().isBadRequest());
        http.perform(get("/v1/workspaces/"+other+"/members").param("after",page.getFirst().id().toString())
                .with(login(a,true))).andExpect(status().isNotFound());
    }
}
