package ai.athenz.crm.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.flywaydb.core.Flyway;

// Only selected explicitly by make migrate / seed-demo. Never packaged.
@SpringBootTest
class LocalData {
    @Autowired WorkspaceService workspaces;
    @Autowired Flyway flyway;

    @Test void migrated() {
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test void seed() {
        assertThat(System.getenv("DB_URL")).isEqualTo("jdbc:postgresql://localhost:5434/crm");
        assertThat(System.getenv("OIDC_ISSUER")).isEqualTo("http://localhost:8180/realms/crm");
        seedOwner("11111111-1111-4111-8111-111111111111","alice","North Studio");
        seedOwner("22222222-2222-4222-8222-222222222222","bob","South Studio");
    }

    private void seedOwner(String id,String name,String workspace) {
        var user = new WorkspaceService.Principal(System.getenv("OIDC_ISSUER"),id,name+"@example.test");
        var tenant = workspaces.create(user,workspace,UUID.fromString(id),UUID.randomUUID());
        assertThat(workspaces.members(user,tenant,name,null)).anyMatch(member -> member.role()==Role.OWNER);
    }
}
