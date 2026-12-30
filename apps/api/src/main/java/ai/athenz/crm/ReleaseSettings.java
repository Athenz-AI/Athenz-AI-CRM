package ai.athenz.crm;

import java.net.URI;
import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.springframework.core.env.Environment;

final class ReleaseSettings {
    private ReleaseSettings() {}

    static void validate(Environment env) {
        var profiles = Arrays.asList(env.getActiveProfiles());
        check("127.0.0.1".equals(env.getProperty("server.address")), "loopback bind");
        if (profiles.equals(java.util.List.of("local"))) return;
        check(profiles.equals(java.util.List.of("prod")), "prod profile");
        check("127.0.0.1".equals(env.getProperty("management.server.address"))
                && !java.util.Objects.equals(env.getProperty("management.server.port"),env.getProperty("server.port")), "separate management port");
        check("true".equals(env.getProperty("server.servlet.session.cookie.secure"))
                && "true".equals(env.getProperty("server.servlet.session.cookie.http-only"))
                && "lax".equals(env.getProperty("server.servlet.session.cookie.same-site")), "cookie policy");
        check("false".equals(env.getProperty("spring.flyway.enabled"))
                && !env.containsProperty("MIGRATION_PASSWORD"), "separate migration credentials");
        check("crm_app".equals(env.getProperty("spring.datasource.username")), "runtime role");
        database(env.getProperty("spring.datasource.url"));
        https(env.getProperty("APP_ORIGIN"), true);
        https(env.getProperty("OIDC_ISSUER"), false);
        secret(env.getProperty("DB_PASSWORD"));
        secret(env.getProperty("OIDC_SECRET"));
        check(Crm.class.getResource("/static/index.html") != null, "bundled frontend");
    }

    static void migrate() {
        String url = System.getenv("DB_URL");
        database(url);
        String password = System.getenv("MIGRATION_PASSWORD");
        secret(password);
        Flyway.configure().dataSource(url, "crm_migrator", password)
                .cleanDisabled(true).load().migrate();
    }

    static void database(String url) {
        check(url != null && url.matches("jdbc:postgresql://[a-zA-Z0-9.-]+(:[0-9]+)?/[a-zA-Z0-9_]+"
                + "[?]sslmode=verify-full(&sslrootcert=/[a-zA-Z0-9_./-]+)?"), "verified PostgreSQL TLS");
    }

    static void https(String value, boolean origin) {
        URI uri;
        try {
            uri = URI.create(value == null ? "" : value);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalStateException("Invalid HTTPS endpoint");
        }
        check("https".equals(uri.getScheme()) && uri.getHost() != null
                && uri.getHost().contains(".") && !uri.getHost().startsWith("127.")
                && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null
                && (!origin || uri.getPath().isEmpty()), "HTTPS endpoint");
    }

    static void secret(String value) {
        check(value != null && value.strip().length() >= 24, "runtime secret");
    }

    private static void check(boolean valid, String setting) {
        if (!valid) throw new IllegalStateException("Required configuration: " + setting);
    }
}
