package ai.athenz.crm;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ReleaseSettingsTest {
    @Test void rejectsInsecureEndpoints() {
        ReleaseSettings.https("https://crm.example.org", true);
        ReleaseSettings.https("https://id.example.org/realms/crm", false);
        for (String value : new String[]{null, "http://crm.example.org", "https://localhost",
                "https://127.0.0.1", "https://id.example.org/", "https://user@id.example.org",
                "https://crm.example.org?q", "https://crm.example.org#hash", "bad url"}) {
            assertThrows(IllegalStateException.class, () -> ReleaseSettings.https(value, true));
        }
    }

    @Test void rejectsDatabaseDowngradesAndCredentialOverrides() {
        String url = "jdbc:postgresql://postgres.internal:5432/crm?sslmode=verify-full";
        ReleaseSettings.database(url);
        ReleaseSettings.database(url + "&sslrootcert=/etc/crm/ca.pem");
        for (String value : new String[]{null, url.split("[?]")[0], url + "&user=postgres",
                url + "&sslmode=disable", url.replace("verify-full", "require")}) {
            assertThrows(IllegalStateException.class, () -> ReleaseSettings.database(value));
        }
        assertThrows(IllegalStateException.class, () -> ReleaseSettings.secret("short"));
    }

    @Test void requiresExplicitIsolatedProfile() {
        var env = new MockEnvironment().withProperty("server.address", "127.0.0.1");
        assertThrows(IllegalStateException.class, () -> ReleaseSettings.validate(env));
        env.setActiveProfiles("local");
        ReleaseSettings.validate(env);
        env.setActiveProfiles("prod", "local");
        assertThrows(IllegalStateException.class, () -> ReleaseSettings.validate(env));
        env.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> ReleaseSettings.validate(env));
        env.setProperty("server.address", "0.0.0.0");
        assertThrows(IllegalStateException.class, () -> ReleaseSettings.validate(env));
    }
}
