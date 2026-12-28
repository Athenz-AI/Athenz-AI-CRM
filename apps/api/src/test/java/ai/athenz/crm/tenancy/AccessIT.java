package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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
class AccessIT {
    @Autowired WorkspaceService workspaces;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    private final Principal owner = principal();
    private MockMvc mvc;
    private UUID tenant;
    private String root;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        tenant = workspaces.create(owner,"Access workspace",randomUUID(),randomUUID());
        root = "/v1/workspaces/"+tenant;
    }

    @ParameterizedTest @EnumSource(Role.class)
    void onlyWorkspaceAdministratorsControlAccessAndSeeUnassignedRecords(Role role) throws Exception {
        Principal caller = role==Role.OWNER ? owner : principal();
        if (role!=Role.OWNER) join(caller,role);
        boolean admin = role==Role.OWNER || role==Role.ADMIN;
        boolean sales = admin || role==Role.MANAGER || role==Role.REP;
        UUID rep = join(principal(),Role.REP);
        UUID account = create(owner,"accounts","{\"name\":\"Unassigned\",\"unassigned\":true}");
        String access = root+"/access/accounts/"+account;
        read(caller,root+"/accounts/"+account).andExpect(status().is(admin ? 200 : sales ? 404 : 403));
        ResultActions rows = read(caller,root+"/accounts?ownership=UNASSIGNED").andExpect(status().is(sales ? 200 : 403));
        if (sales) rows.andExpect(jsonPath("$.length()").value(admin ? 1 : 0));
        read(caller,root+"/teams").andExpect(status().is(admin ? 200 : 403));
        read(caller,access).andExpect(status().is(admin ? 200 : 403));
        write(caller,post(root+"/teams").header("Idempotency-Key",randomUUID()),team(rep))
            .andExpect(status().is(admin ? 201 : 403));
        write(caller,put(access),assignment(1,rep)).andExpect(status().is(admin ? 200 : 403));
        read(owner,access).andExpect(jsonPath("$.version").value(admin ? 2 : 1));
    }

    @ParameterizedTest @ValueSource(strings={"leads","accounts","contacts"})
    void grantsAreScopedToTheRecordAndRemovedOnReassignmentAndRevocation(String kind) throws Exception {
        Principal rep = principal();
        Principal editor = principal();
        Principal manager = principal();
        UUID repId = join(rep,Role.REP);
        UUID editorId = join(editor,Role.REP);
        UUID managerId = join(manager,Role.MANAGER);
        String draft = switch (kind) {
            case "accounts" -> "{\"name\":\"Sales agency\"}";
            case "contacts" -> "{\"name\":\"Contact\",\"provenance\":\"Synthetic\"}";
            default -> """
                {"name":"Lead","source":"REFERRAL","channel":"EMAIL","provenance":"Synthetic","permissionBasis":"UNKNOWN"}
                """;
        };
        UUID id = create(rep,kind,draft);
        UUID unrelated = create(owner,kind,draft);
        String row = root+"/"+kind+"/"+id;
        String access = root+"/access/"+kind+"/"+id;
        read(rep,row).andExpect(status().isOk());
        read(editor,row).andExpect(status().isNotFound());
        read(manager,row).andExpect(status().isNotFound());
        UUID teamId = create(owner,"teams",team(managerId,repId,editorId));
        read(manager,row).andExpect(status().isOk());
        read(editor,row).andExpect(status().isNotFound());
        read(manager,root+"/"+kind+"/"+unrelated).andExpect(status().isNotFound());
        write(owner,put(root+"/teams/"+teamId),versionedTeam(1,repId,editorId)).andExpect(status().isOk());
        read(manager,row).andExpect(status().isNotFound());
        write(owner,put(access),assignment(1,repId,editorId)).andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.memberIds[0]").value(editorId.toString()));
        read(editor,row).andExpect(status().isOk());
        read(editor,root+"/"+kind).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id.toString()));
        read(editor,root+"/"+kind+"/"+unrelated).andExpect(status().isNotFound());
        write(editor,put(access),assignment(2,editorId)).andExpect(status().isForbidden());
        write(editor,post(row+"/archive"),"{\"version\":1}").andExpect(status().isConflict());
        write(owner,put(access),assignment(1,editorId)).andExpect(status().isConflict());
        write(owner,put(access),assignment(2,repId)).andExpect(status().isOk());
        read(editor,row).andExpect(status().isNotFound());
        write(editor,post(row+"/archive"),"{\"version\":3}").andExpect(status().isNotFound());
        write(owner,put(access),assignment(3,editorId,managerId)).andExpect(status().isOk());
        read(rep,row).andExpect(status().isNotFound());
        read(editor,row).andExpect(status().isOk()).andExpect(jsonPath("$.ownerId").value(editorId.toString()));
        read(manager,row).andExpect(status().isOk());
        workspaces.revoke(owner,tenant,managerId,randomUUID());
        read(manager,row).andExpect(status().isNotFound());
        join(manager,Role.MANAGER);
        read(manager,row).andExpect(status().isNotFound());
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(rep,tenant,false);
            assertThat(db.queryForObject("select count(*) from "+kind+" where tenant_id=? and id=?",Integer.class,tenant,id))
                .isZero();
        });
    }

    @Test void teamCreationReplaysAndMembershipChangesRequireCurrentVersion() throws Exception {
        UUID rep = join(principal(),Role.REP);
        UUID manager = join(principal(),Role.MANAGER);
        UUID key = randomUUID();
        String path = root+"/teams";
        String body = team(rep,manager);
        UUID id = created(write(owner,post(path).header("Idempotency-Key",key),body));
        assertThat(created(write(owner,post(path).header("Idempotency-Key",key),body))).isEqualTo(id);
        write(owner,post(path).header("Idempotency-Key",key),team(rep)).andExpect(status().isConflict());
        read(owner,path).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].memberIds.length()").value(2));
        write(owner,put(path+"/"+id),versionedTeam(1,manager)).andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(2));
        write(owner,put(path+"/"+id),versionedTeam(1,rep)).andExpect(status().isConflict());
        read(owner,path).andExpect(jsonPath("$[0].memberIds[0]").value(manager.toString()));
        write(owner,post(path).header("Idempotency-Key",randomUUID()),team(rep,rep)).andExpect(status().isBadRequest());
    }

    @Test void rejectsForeignRecordsInvalidMembersAndMissingCsrfWithoutChangingAccess() throws Exception {
        UUID outside = workspaces.create(owner,"Other workspace",randomUUID(),randomUUID());
        UUID foreign = workspaces.members(owner,outside,"",null).getFirst().id();
        UUID pending = workspaces.invite(owner,tenant,principal().email(),Role.REP,randomUUID(),randomUUID());
        UUID revoked = join(principal(),Role.REP);
        workspaces.revoke(owner,tenant,revoked,randomUUID());
        UUID eligible = join(principal(),Role.REP);
        UUID id = create(owner,"accounts","{\"name\":\"Private\"}");
        String path = root+"/access/accounts/"+id;
        String otherPath = "/v1/workspaces/"+outside+"/access/accounts/"+id;
        read(owner,otherPath).andExpect(status().isNotFound());
        write(owner,put(otherPath),assignment(1,foreign)).andExpect(status().isNotFound());
        mvc.perform(actor(owner,put(path)).contentType("application/json").content(assignment(1,eligible)))
            .andExpect(status().isForbidden());
        for (UUID invalid : List.of(foreign,pending,revoked,join(principal(),Role.DELIVERY),join(principal(),Role.READ_ONLY))) {
            write(owner,put(path),assignment(1,invalid)).andExpect(status().isNotFound());
            write(owner,put(path),assignment(1,eligible,invalid)).andExpect(status().isNotFound());
            write(owner,post(root+"/teams").header("Idempotency-Key",randomUUID()),team(eligible,invalid))
                .andExpect(status().isNotFound());
        }
        write(owner,put(path),assignment(1,null,eligible,eligible)).andExpect(status().isBadRequest());
        write(owner,put(path),assignment(1,null).replace("\"version\":1","\"version\":1.5")).andExpect(status().isBadRequest());
        read(owner,path).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.memberIds.length()").value(0));
        read(owner,root+"/teams").andExpect(jsonPath("$.length()").value(0));
    }

    @Test void runtimeRepCannotReassignOwnedLeadEvenWithRequestContext() throws Exception {
        Principal rep = principal();
        UUID original = join(rep,Role.REP);
        UUID replacement = join(principal(),Role.REP);
        UUID id = create(rep,"leads","""
            {"name":"Lead","source":"REFERRAL","channel":"EMAIL","provenance":"Synthetic","permissionBasis":"UNKNOWN"}
            """);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(rep,tenant,true);
            db.queryForObject("select set_config('crm.request',gen_random_uuid()::text,true)",String.class);
            db.update("update leads set owner_id=?,version=version+1 where tenant_id=? and id=?",replacement,tenant,id);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("row-level security policy");
        // Retain visibility through an explicit share, so the ownership trigger must also deny the write.
        write(owner,put(root+"/access/leads/"+id),assignment(1,original,original)).andExpect(status().isOk());
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(rep,tenant,true);
            db.queryForObject("select set_config('crm.request',gen_random_uuid()::text,true)",String.class);
            db.update("update leads set owner_id=?,version=version+1 where tenant_id=? and id=?",replacement,tenant,id);
        })).isInstanceOf(DataAccessException.class).hasStackTraceContaining("Sales administration denied");
        read(rep,root+"/leads/"+id).andExpect(status().isOk())
            .andExpect(jsonPath("$.ownerId").value(original.toString())).andExpect(jsonPath("$.version").value(2));
    }

    @Test void sharedEditorCanEditUntilTheShareIsRevoked() throws Exception {
        Principal editor = principal();
        UUID editorId = join(editor,Role.REP);
        UUID account = create(owner,"accounts","{\"name\":\"Account\"}");
        String access = root+"/access/accounts/"+account;
        String row = root+"/accounts/"+account;
        write(owner,put(access),assignment(1,null,editorId)).andExpect(status().isOk());
        write(editor,put(row),"{\"name\":\"Edited\",\"version\":2}").andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(3));
        write(owner,put(access),assignment(3,null)).andExpect(status().isOk());
        write(editor,put(row),"{\"name\":\"Forbidden\",\"version\":4}").andExpect(status().isNotFound());
        read(owner,row).andExpect(jsonPath("$.name").value("Edited")).andExpect(jsonPath("$.version").value(4));
    }

    @Test void competingAssignmentsHaveExactlyOneWinner() throws Exception {
        UUID rep = join(principal(),Role.REP);
        UUID manager = join(principal(),Role.MANAGER);
        UUID contact = create(owner,"contacts","{\"name\":\"Customer\",\"provenance\":\"Synthetic\"}");
        String path = root+"/access/contacts/"+contact;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> write(owner,put(path),assignment(1,rep)).andReturn().getResponse().getStatus());
            var two = pool.submit(() -> write(owner,put(path),assignment(1,manager)).andReturn().getResponse().getStatus());
            assertThat(List.of(one.get(30,TimeUnit.SECONDS),two.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        read(owner,path).andExpect(jsonPath("$.version").value(2));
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

    private static String ids(UUID... members) {
        return Stream.of(members).map(id -> "\""+id+"\"").collect(Collectors.joining(",","[","]"));
    }

    private static String team(UUID... members) {
        return "{\"name\":\"Synthetic sales\",\"memberIds\":"+ids(members)+"}";
    }

    private static String versionedTeam(int version,UUID... members) {
        return "{\"version\":"+version+","+team(members).substring(1);
    }

    private static String assignment(int version,UUID owner,UUID... editors) {
        String ownerValue = owner==null ? "null" : "\""+owner+"\"";
        return "{\"ownerId\":"+ownerValue+",\"version\":"+version+",\"memberIds\":"+ids(editors)+"}";
    }
}
