# Backup and restore

Targets: lose at most 1 hour of data and restore within 4 hours. `make restore-test` proves the procedure with synthetic data. The targets are unproven for production until a drill runs on the real host.

## How it works

- A daily physical base backup and continuous WAL archiving cover a whole PostgreSQL cluster. That includes every database in it, roles and policies.
- The `crm_backup` role can only replicate and read server statistics. It cannot read a table. A plain `pg_dump` as `crm_migrator` fails under forced RLS, and RLS stays as it is.
- Files are encrypted before they reach disk with CMS and AES-256-GCM. The database host holds the public certificate only and cannot read its own backups.
- Each backup is written to a partial directory, validated as a complete archive, checksummed and then published.
- `backup.sh ship` copies new files off the host every 10 minutes. With `archive_timeout = 900`, the worst expected loss is about 25 minutes plus copy time.
- Someone who can write to the store could replace a whole backup with a forged one, because writing needs only the public certificate. Use append-only or versioned off-site storage.

## What is covered

|Data|How|
|---|---|
|CRM database|Cluster `crm`|
|Keycloak database|The same cluster, or a second instance of these units named `identity` if it has its own|
|Object storage|Not used by the application yet. Add versioned replication before the first feature that stores files|
|Configuration and secrets|Not in these backups. Keep `/etc/athenz`, the systemd units, the tunnel credential and the realm settings in the secret manager with their own recovery copy|
|Decryption key|Never on the server. See below|

The Gmail token key (`crm.gmail.key`) is configuration. Without it, stored Gmail connections must be made again after a restore.

The ledger holds record IDs and one-way digests of opted-out addresses. Someone who already knows an address could check whether it is listed, so store the ledger as carefully as the backups. The check unit assumes the CRM database is named like the cluster, `crm`. A cluster without the CRM, such as `identity`, needs a drop-in that removes the ledger step.

Backups keep erased data until they expire, 30 days by default. Tell customers this in the privacy terms.

## Set up

1. On an offline, trusted machine create a key pair. Keep two copies of `backup-key.pem` in separate places that at least two people can reach, for example the secret manager and a sealed offline copy. Copy only the certificate to the server.

   ```
   openssl req -x509 -newkey rsa:4096 -days 1825 -subj /CN=athenz-backup -keyout backup-key.pem -out backup-cert.pem
   ```

2. Run `role.sql` as the database administrator. Allow `crm_backup` a `replication` connection and a connection to the `postgres` database in `pg_hba.conf`, over TLS or loopback only.
3. Install `scripts/backup*.sh`, `scripts/archive-wal.sh`, `scripts/privacy-ledger.sh` and `scripts/restore*.sh` in `/opt/athenz/scripts`, owned by root.
4. Set `archive_mode = on`, `archive_timeout = 900` and `archive_command = 'bash /opt/athenz/scripts/archive-wal.sh "%p" "%f"'`. Give the PostgreSQL service `BACKUP_DIR`, `BACKUP_CERT` and `BACKUP_CLUSTER`, and write access to the WAL directory. Restart PostgreSQL.
5. Create `/etc/athenz/backup-crm.env`, mode 0600. The units run on the database host as `postgres`, which also writes the WAL files. Put the role password in that user's `.pgpass`.

   ```
   BACKUP_DIR=/var/backups/athenz
   BACKUP_CLUSTER=crm
   BACKUP_CERT=/etc/athenz/backup-cert.pem
   BACKUP_OFFSITE=/etc/athenz/backup-offsite
   BACKUP_RETENTION_DAYS=30
   PGHOST=127.0.0.1
   PGUSER=crm_backup
   ```

6. Supply `/etc/athenz/backup-offsite`, which copies the directory it is given and never deletes remote files, and `/etc/athenz/backup-alert`, which must reach a person.
7. Enable `athenz-backup@crm.timer` and `athenz-backup-check@crm.timer`. Stop the backup role's access for a few minutes and confirm that the alert arrives.

Unshipped base backups and WAL grow if archiving stalls. Alert on disk space as well. With managed PostgreSQL, use its point-in-time recovery instead and still run the checks in the drill against a restored copy.

## Restore

1. Record the incident time and stop writes if the source still runs. Never restore over the source.
2. On an isolated host fetch the backup directory from off-site storage and the private key from the secret manager. Block outbound traffic.
3. Run the restore. It refuses an existing directory, damaged or missing chunks and a wrong key. Add a target time with a UTC offset for a point before the incident.

   ```
   BACKUP_DIR=... BACKUP_CERT=... BACKUP_KEY=... scripts/restore.sh BACKUP_ID /new/data/directory PORT ['2026-12-30 10:15:00+00']
   ```

4. Start PostgreSQL on that directory. Damaged WAL stops recovery with an error instead of ending it early.
5. Repeat the checks in `scripts/restore-test.sh`: migration history, roles, forced RLS, row counts, audit tables and tenant isolation.
6. Before starting the application, keep AI, voice and Gmail off. Fetch the newest file in `privacy-ledger/` from off-site storage, even when restoring to an earlier time, and run `scripts/privacy-ledger.sh replay FILE`. It reapplies erasures, opt-outs and closed workspaces, and is safe to repeat. Repeat membership revocations made after the recovery point by hand. Reconcile Gmail deliveries in `SENDING` or `UNKNOWN` by hand.
7. Record the elapsed time and the data gap. Cutover needs explicit approval.
