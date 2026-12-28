package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import com.jayway.jsonpath.JsonPath;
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

@SpringBootTest
class FieldIT {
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
        tenant = workspaces.create(owner,"Field workspace",randomUUID(),randomUUID());
        root = "/v1/workspaces/"+tenant;
    }

    private static final String DEFINITION = """
        {"name":"Category","type":"CHOICE","required":true,"options":["Studio","Agency"]}
        """;
    private static String value(UUID id,long version,String text) {
        return """
            {"fieldId":"%s","version":%d,"value":"%s"}
            """.formatted(id,version,text);
    }
    private static String account(String values) {
        return "{\"name\":\"Example\",\"customFields\":["+values+"]}";
    }

    @Test void definitionsAndValuesRespectScopeVersionsAndReceipts() throws Exception {
        String path = root+"/fields/accounts";
        Principal rep = principal();
        UUID repId = join(rep,Role.REP);
        write(rep,post(path).header("Idempotency-Key",randomUUID()),DEFINITION).andExpect(status().isForbidden());
        UUID key = randomUUID();
        UUID field = created(write(owner,post(path).header("Idempotency-Key",key),DEFINITION));
        assertThat(created(write(owner,post(path).header("Idempotency-Key",key),DEFINITION))).isEqualTo(field);
        write(owner,post(path).header("Idempotency-Key",key),DEFINITION.replace("Category","New"))
            .andExpect(status().isConflict());
        read(rep,path).andExpect(jsonPath("$[0].id").value(field.toString()));
        String value = value(field,1,"Agency");
        UUID receipt = randomUUID();
        UUID record = created(write(owner,post(root+"/accounts").header("Idempotency-Key",receipt),account(value)));
        String values = path+"/records/"+record;
        read(rep,values).andExpect(status().isNotFound());
        read(owner,values).andExpect(jsonPath("$[0].value").value("Agency"));
        write(owner,put(root+"/access/accounts/"+record),
            "{\"version\":1,\"ownerId\":null,\"memberIds\":[\""+repId+"\"]}").andExpect(status().isOk());
        read(rep,values).andExpect(jsonPath("$[0].value").value("Agency"));
        String edit = "{\"version\":1,"+DEFINITION.substring(1);
        write(owner,put(path+"/"+field),edit.replace("Agency","Other")).andExpect(status().isConflict());
        write(owner,put(path+"/"+field),edit.replace("Category","Category name"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        write(owner,put(path+"/"+field),edit).andExpect(status().isConflict());
        assertThat(created(write(owner,post(root+"/accounts").header("Idempotency-Key",receipt),account(value))))
            .isEqualTo(record);
        write(owner,post(root+"/accounts").header("Idempotency-Key",receipt),account(value(field,2,"Studio")))
            .andExpect(status().isConflict());
        write(rep,put(root+"/accounts/"+record),"{\"version\":2,"+account(value).substring(1))
            .andExpect(status().isConflict());
        write(rep,put(root+"/accounts/"+record),"{\"version\":2,"+account(value(field,2,"Studio")).substring(1))
            .andExpect(status().isOk());
        read(owner,values).andExpect(jsonPath("$[0].value").value("Studio"));
        workspaces.revoke(owner,tenant,repId,randomUUID());
        read(rep,values).andExpect(status().isNotFound());
    }

    @Test void rejectsMissingDuplicateAndForeignDefinitionsWithoutCreatingRecords() throws Exception {
        UUID field = create(owner,"fields/accounts",DEFINITION);
        String value = value(field,1,"Studio");
        UUID outside = workspaces.create(owner,"Outside",randomUUID(),randomUUID());
        String foreign = "/v1/workspaces/"+outside+"/accounts";
        write(owner,post(foreign).header("Idempotency-Key",randomUUID()),account(value)).andExpect(status().isNotFound());
        read(owner,foreign).andExpect(jsonPath("$.length()").value(0));
        for (String bad : new String[]{"{\"name\":\"Missing\"}",account(""),account(value+","+value),
                account(value(field,1,"Other"))}) {
            write(owner,post(root+"/accounts").header("Idempotency-Key",randomUUID()),bad)
                .andExpect(status().isBadRequest());
        }
        read(owner,root+"/accounts").andExpect(jsonPath("$.length()").value(0));
        UUID contact = create(owner,"fields/contacts",DEFINITION);
        write(owner,post(root+"/accounts").header("Idempotency-Key",randomUUID()),account(value(contact,1,"Agency")))
            .andExpect(status().isNotFound());
    }

    @Test void contactValuesFollowParentVisibilityAndArchiveState() throws Exception {
        Principal rep = principal();
        join(rep,Role.REP);
        UUID field = create(owner,"fields/contacts",DEFINITION);
        UUID record = create(owner,"contacts","""
            {"name":"Contact","provenance":"Synthetic","customFields":[%s]}
            """.formatted(value(field,1,"Studio")));
        String path = root+"/fields/contacts/records/"+record;
        read(rep,path).andExpect(status().isNotFound());
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(rep,tenant,false);
            assertThat(db.queryForObject("select count(*) from custom_values where record_id=?",Integer.class,record)).isZero();
            assertThat(db.update("delete from custom_values where record_id=?",record)).isZero();
        });
        write(owner,post(root+"/contacts/"+record+"/archive"),"{\"version\":1}").andExpect(status().isOk());
        tx.executeWithoutResult(status -> {
            workspaces.scopeWorkspace(owner,tenant,true);
            assertThat(db.update("delete from custom_values where record_id=?",record)).isZero();
        });
        read(owner,path).andExpect(jsonPath("$[0].value").value("Studio"));
    }

    @Test void omittedValuesArePreservedAndExplicitClearIsAudited() throws Exception {
        UUID field = create(owner,"fields/accounts",DEFINITION.replace("true","false"));
        UUID record = create(owner,"accounts",account(value(field,1,"Agency")));
        String path = root+"/accounts/"+record;
        String values = root+"/fields/accounts/records/"+record;
        write(owner,put(path),"{\"version\":1,\"name\":\"Updated\"}").andExpect(status().isOk());
        read(owner,values).andExpect(jsonPath("$[0].value").value("Agency"));
        write(owner,put(path),"{\"version\":2,\"name\":\"Cleared\",\"customFields\":[]}")
            .andExpect(status().isOk());
        read(owner,values).andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest @ValueSource(strings={"TEXT","BOOLEAN","NUMBER","DATE"})
    void validatesTypedLeadFieldsAndRollsBackInvalidEdits(String type) throws Exception {
        UUID field = create(owner,"fields/leads",
            "{\"name\":\"Detail\",\"required\":true,\"options\":[],\"type\":\""+type+"\"}");
        String good = switch (type) {
            case "BOOLEAN" -> "false";
            case "NUMBER" -> "-120.25";
            case "DATE" -> "2024-02-29";
            default -> "Referral";
        };
        String bad = switch (type) {
            case "BOOLEAN" -> "maybe";
            case "NUMBER" -> "NaN";
            case "DATE" -> "2023-02-29";
            default -> "a".repeat(501);
        };
        String profile = """
            {"name":"Example","company":"","email":"","phone":"","domain":"","customFields":[%s]}
            """;
        UUID id = create(owner,"leads","""
            {"source":"EVENT","channel":"EMAIL","provenance":"Synthetic","permissionBasis":"UNKNOWN",
            """+profile.formatted(value(field,1,good)).substring(1));
        String row = root+"/leads/"+id;
        write(owner,patch(row),"{\"version\":1,"+profile.formatted(value(field,1,bad)).substring(1))
            .andExpect(status().isBadRequest());
        read(owner,row).andExpect(jsonPath("$.version").value(1));
        read(owner,root+"/fields/leads/records/"+id).andExpect(jsonPath("$[0].value").value(good));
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

}
