-- Run once per PostgreSQL cluster as its administrator, with BACKUP_PASSWORD supplied by a secret manager.
-- REPLICATION copies the whole cluster without reading tables, so forced RLS stays unchanged.
\getenv backup BACKUP_PASSWORD
BEGIN;
CREATE ROLE crm_backup LOGIN REPLICATION NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS CONNECTION LIMIT 3 PASSWORD :'backup';
GRANT pg_monitor TO crm_backup;
COMMIT;
