package ai.athenz.crm.tenancy;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;

class RoleTest {
    @ParameterizedTest @EnumSource(Role.class)
    void checksEveryTarget(Role role) {
        for (Role target : Role.values()) {
            boolean permitted = switch (role) {
                case OWNER -> target != Role.OWNER;
                case ADMIN -> target != Role.OWNER && target != Role.ADMIN;
                default -> false;
            };
            assertEquals(permitted,role.manages(target));
        }
    }

    @Test void noModuleCycles() {
        SlicesRuleDefinition.slices().matching("ai.athenz.crm.(*)..").should().beFreeOfCycles()
            .check(new ClassFileImporter().importPackages("ai.athenz.crm"));
    }
}
