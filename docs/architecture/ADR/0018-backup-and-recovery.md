# Backup and recovery

Use physical base backups with continuous WAL archiving, encrypted to a public certificate. See the [runbook](../../infra/backup/README.md).

- A logical dump needs a role that can read every tenant. Forced RLS blocks that for `crm_migrator`, and granting BYPASSRLS would weaken isolation. `crm_backup` replicates blocks and cannot read a table.
- A daily copy alone cannot meet a one-hour loss target. WAL is archived at least every 15 minutes when there is activity and shipped every 10 minutes.
- OpenSSL CMS with AES-256-GCM is a standard authenticated format and is already present on the host. The private key stays offline, so a compromised server cannot read old backups.
- `restore.sh` writes only to a new directory, listens on loopback and turns archiving off so a copy cannot damage the source archive.
- `make restore-test` compares every table, policy, function and role after destroying the source, and proves that damaged input is refused.

Managed PostgreSQL with point-in-time recovery is an acceptable replacement if the founder chooses it.
