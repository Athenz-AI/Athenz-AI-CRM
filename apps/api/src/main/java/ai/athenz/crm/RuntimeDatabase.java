package ai.athenz.crm;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Profile("prod")
final class RuntimeDatabase implements SmartInitializingSingleton {
    private final JdbcTemplate jdbc;

    RuntimeDatabase(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void afterSingletonsInstantiated() {
        Boolean safe = jdbc.queryForObject("""
                SELECT current_user = 'crm_app'
                  AND NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolreplication)
                  AND NOT pg_has_role('crm_migrator','MEMBER')
                  AND NOT has_schema_privilege('public','CREATE')
                  AND has_table_privilege('public.pipelines','SELECT')
                  AND row_security_active('public.pipelines'::regclass)
                  AND EXISTS (SELECT FROM pg_stat_ssl WHERE pid = pg_backend_pid() AND ssl)
                FROM pg_roles WHERE rolname = current_user
                """, Boolean.class);
        if (!Boolean.TRUE.equals(safe)) throw new IllegalStateException("Unsafe CRM database role or connection");
    }
}
