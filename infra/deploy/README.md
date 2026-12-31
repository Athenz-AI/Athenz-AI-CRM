# Staging and production operations

One Linux host runs the CRM, and `scripts/deploy.sh` installs signed releases on it. Read this with the [Cloudflare runbook](../cloudflare/README.md) and the [backup runbook](../backup/README.md).

Status: rehearsed on a workstation with `make staging-rehearsal`. Not yet run on a real host.

## Build and sign

1. On a clean checkout of the approved commit run `make release`. It includes the security scan and writes a software bill of materials.
2. On a trusted machine create the release key once: `openssl genrsa -aes256 -out release.key 4096`, then `openssl rsa -in release.key -pubout -out release.pub`. Keep the private key away from the server, the repository and CI.
3. Run `scripts/sign-release.sh release.key OUTPUT_DIRECTORY` and copy the resulting directory to the host.

## Prepare the host once

- Install Java 21, OpenSSL, curl, Python 3 and the PostgreSQL 18 client. Copy `scripts/` to `/opt/athenz/scripts`, owned by root.
- Put `release.pub` in `/etc/athenz`. Follow the Cloudflare runbook for `runtime.env`, `migrate.env`, the service accounts and the tunnel.
- Install the units from `infra/cloudflare`, `infra/backup` and `infra/monitoring`.

## Identity

Keycloak needs its own PostgreSQL database and database role, HTTPS, and the `athenz` theme.

1. Create a temporary service account with `kc.sh bootstrap-admin service`. Export it as `KC_ADMIN_CLIENT` and `KC_ADMIN_SECRET`.
2. Copy `infra/identity/production.example.json`, fill it in, and set `CRM_OIDC_SECRET` and `SMTP_PASSWORD`.
3. Run `scripts/identity.py apply CONFIG`. It turns off self-registration, requires verified email and one exact redirect address, limits password guessing, and requires a one-time code from everyone. The CRM keeps roles, and Keycloak does not know them, so requiring a code from everyone is what guarantees it for owners and admins.
4. Create one named administrator with a one-time code, then delete the temporary service account.
5. Run `scripts/identity.py check CONFIG` after every console change and every upgrade.

Upgrade Keycloak by reading its migration notes, taking a verified backup, upgrading staging, running the check and the smoke test, then repeating on production. Its database migrates on first start and cannot be downgraded, so going back means restoring the backup.

## Verify the drafting agents on staging

- Run Ollama on the CRM host with its listener on loopback port 11434. Install the pinned application model, `qwen2.5:7b`, and check that it can generate a structured reply with synthetic input before enabling the worker. Staging needs enough CPU and memory for the model to finish within the two-minute request deadline.
- Set `CRM_AGENTS_ENABLED=true` in the staging runtime environment and restart the API. Keep `CRM_VOICE_ENABLED=false` for a drafting-only rollout. Verify new jobs progress from Scheduled through Generating to Ready for review. Reopen the record and confirm edited approvals persist.
- Use an active enquiry for Enquiry, a due and consented lead for Email, an open deal for Proposal, and a won deal for Project Manager. For Handover, set the won deal's delivery phase to Testing or later. Confirm drafts use the deal brief and requirements and review the generated details before sharing.
- Gmail delivery requires `CRM_GMAIL_ENABLED=true`, the separate Gmail OAuth web client, the exact HTTPS callback `/v1/gmail/callback` on the CRM origin, a designated sender, and the token encryption key. Configure these through the protected runtime environment. Confirm the mailbox connects and use an authorized, controlled inbox for a delivery rehearsal before sending to clients. A Gmail acceptance response confirms provider submission and the recipient mailbox confirms delivery.
- Review the agent queue age and failures in monitoring. Turn off drafting again if jobs cannot complete within the configured deadline. For an uncertain mail submission, reconcile Gmail Sent before trying again.

## Deploy and roll back

|Command|What it does|
|---|---|
|`deploy.sh install DIR`|Checks the signature, files, schema compatibility and a backup under 30 minutes old. Migrates as a separate role, switches, and waits for readiness. Returns to the previous release if the new one is unhealthy|
|`deploy.sh rollback`|Starts the previous release if the current schema still supports it|
|`deploy.sh status`|Shows the current and previous release and recent history|

The database never moves backwards. `compatibility` records the oldest code each schema supports. When rollback is refused, fix forward or restore into a new database.

V20 rewrites `leads` under an exclusive lock. Install it in a quiet period.

## Rotate secrets

|Secret|How|
|---|---|
|Database password|`rotate-secret.sh database`. Restores the old one if the CRM does not become ready|
|Keycloak client secret|`rotate-secret.sh identity`, then sign in once to confirm|
|Migration and backup passwords|Change the role password as the database administrator, then `migrate.env` or `.pgpass`|
|Release key|Install the new public key next to a release signed with it. Old releases can no longer be rolled back to|
|Backup key|Issue a new certificate. Keep the old private key until every backup made with it has expired|
|Tunnel credential|Create a new tunnel credential in Cloudflare and delete the old one|

Rotate on a schedule the founder sets, and at once when someone with access leaves. Every restart signs everyone out.

## Monitoring

`monitor.py` runs every minute and refuses to start until every alert has a named owner in `/etc/athenz/monitor.json`.

|Alert|Fires when|First step|
|---|---|---|
|readiness|The CRM or its database is not ready|`journalctl -u athenz-crm`, then PostgreSQL|
|metrics|Metrics are missing|Check the management port|
|errors|Over 2% of at least 20 requests in a minute failed|Search the log by status, consider rollback|
|latency|Over 5% of requests took more than 500 ms|Check the database and recent changes|
|database_pool|Requests waited for a connection twice in a row|Look for long queries|
|queue_age|A due AI job waited over 5 minutes|Check the model service|
|failed_jobs|Over 5 AI jobs failed in an hour|Check the model service|
|backup|No passing backup check for 30 minutes|`journalctl -u athenz-backup-check@crm`|
|disk|Under 15% free|Check WAL and backups first|
|certificate|Expires within 14 days|Renew it|
|identity|Keycloak is unreachable|Signed-in people keep working. Do not restart the CRM|

Set `heartbeat` to an outside service that alerts when pings stop. Nothing on this host can report that the host is down.

Logs are JSON with a request ID, method, route template, status and duration. They hold no addresses, record IDs, names or tokens.

## Prove staging

1. Create two test accounts with one-time codes. List only the first in `CRM_WORKSPACE_CREATORS`.
2. From another machine run `node scripts/staging-smoke.mjs` with the variables at the top of that file. Run it once with `CHECK_IDLE_EXPIRY=yes`.
3. On the host repeat the failure drills: stop PostgreSQL, stop Keycloak, restart the CRM, install a release and roll it back, restore a backup and rotate both secrets. Confirm that a person receives each alert.

## Raise a workspace limit

Workspaces start with 25 members and 50,000 records. Twenty CSV uploads a day are allowed. The CRM cannot change its own limits. As the database administrator, using the workspace ID the customer sees in Settings:

```
ALTER TABLE workspaces DISABLE TRIGGER workspace_changed;
UPDATE workspaces SET record_limit = 100000 WHERE tenant_id = '<workspace id>';
ALTER TABLE workspaces ENABLE TRIGGER workspace_changed;
```

Run all three in one transaction and record who approved it. List speed was measured up to 100,000 leads in one workspace.

## Known limits

- Sessions live in memory. A restart signs everyone out, and a second instance would break sign-in. Run one instance until sessions are shared.
- The CRM reads Keycloak's settings at startup, so it cannot start while Keycloak is down. The unit keeps retrying.
- A release causes a short outage while the service restarts.
