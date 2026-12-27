# Athenz CRM operations

M0 is local development with synthetic records. The [M0 report](../audits/M0-ACCEPTANCE.md) records what has actually been verified. Production procedures below are design and rehearsal criteria. External environments, operators, live identity, providers and release authorization remain pending in the [approval register](PROVIDER_APPROVALS.md).

## Local bootstrap and triage

1. Use a clean project directory and the prerequisites in the [README](../../README.md). Check that the Docker context is local and dedicated to development. Never attach existing customer volumes or pass live credentials. Use `make bootstrap` at the repository root. The local initializer generates random values in ignored `.env`. Restrict that file to the developer account and exclude it from logs, support tickets and artifacts.
2. Inspect `docker compose config --quiet` and `docker compose ps`. Verify the database, identity discovery and private storage checks in [infra](../../infra/README.md). Check startup failures locally with redaction. Do not publish rendered Compose configuration or raw provider logs. Persistent PostgreSQL roles retain their original credentials across container restarts. Changing the file alone cannot rotate those roles.
3. Use `make dev` and the README URLs. Exercise synthetic sign-in, workspace selection and logout. Verify that a second unrelated account cannot list the first team's members. Use `make verify-milestone` with the documented milestone arguments and retain redacted reports. If a prerequisite fails, capture its exit code and stop dependent gates.
4. Stop app processes and use `docker compose stop` to preserve local state. Never remove volumes as a troubleshooting shortcut. For migration or restore verification, use isolated storage and ports with a distinct database and restricted credentials.

## Release and migration procedure

- Record approved environment, source revision, image digests, dependency and security reports, configuration version, schema version, restore point, responsible engineer and rollback criteria. Require green previous and current gates. Reject development identity, test credentials, seed scripts, test adapters and production data in lower environments. Use private networks, TLS, least-privilege identities, encrypted storage and secret references.
- Validate Flyway history and checksums. Exercise both empty and populated upgrades in isolation. Apply additive migrations as the separate migration role with bounded lock and statement timeouts. Confirm `crm_app` is neither owner, superuser nor BYPASSRLS and cannot create objects or change migration history. Verify forced policies, tenant-consistent foreign keys, audit writes and missing-context denial after migration. Never disable RLS or edit an applied migration to fix a failure.
- Verify readiness, sign-in, role checks, error rates, latency, queue age and storage privacy before admitting traffic. On failure stop rollout, pause unsafe workers and preserve evidence. Use the previous signed release only when compatible with the expanded schema. Otherwise keep writes paused, test a corrective migration or restore to a new environment. Reconcile intervening writes and external effects before approved cutover. Remove old schema only after backfill validation and the rollback window.
- No staging or production deployment is configured by this procedure. Require founder authorization for the exact production release and destination.

## Access, secrets and incidents

|Event|Immediate response|Recovery evidence|
|---|---|---|
|Suspected cross-tenant exposure or unauthorized action|Quarantine affected route, worker or environment. Disable outbound actions. Notify incident lead, security, privacy lead and founder through approved channels. Restrict evidence access.|Reproduce with synthetic data, patch, add regression, run role and tenant matrix across all entry points. Obtain incident lead clearance and legal review of notification duties.|
|Compromised identity or membership|Disable identity and sessions at the IdP for compromise. An authorized owner revokes the affected invitation or membership in workspace settings or via DELETE /v1/workspaces/{id}/members/{member}. Check all relevant workspaces and delegated grants. Escalate sole-owner cases without self-granting access.|Old session and queued work denied, pending invitations invalidated, active links expired or blocked, actor and correlation recorded. IdP logout alone may leave application sessions active.|
|Secret disclosure|Contain affected integration, revoke exposed credential, issue restricted replacement in secret manager, rotate dependent services, invalidate stale sessions and grants. For planned rotation cut over and test before retiring prior credential.|Old credential fails, new credential passes least-privilege test, identify exposure window and review access trail without logging values.|
|Provider timeout or revoked token|Pause affected account, show disconnected or UNKNOWN, stop sends, validate account binding and authorization before reconnecting.|Reconcile provider IDs, cursor and confirmed delivery separately from acceptance. Resume only after consent, suppression and rate checks. Never retry an uncertain irreversible action blindly.|
|Availability or storage failure|Check readiness, pool saturation, errors, queue lag and recent deploys. Isolate failure, apply backpressure, pause affected consumers and prevent false success.|Restore dependencies, verify references and retries, check error and backlog trends, replay only authorized work.|

Record UTC timeline, impact, affected environment and revision, request IDs, decisions, actions, owner and follow-up deadline in a restricted incident record. Preserve minimized evidence with access controls. Exclude tokens, payloads, contact details and payment data. Confirm named escalation routes and on-call coverage before staging. Conduct a review and track corrective work to regression proof.

## Restricted operations for later gates

Leave unavailable operations blocked. Direct database edits, shared credentials and unscoped support exports are prohibited.

- **Support access** defaults to metadata. Require explicit customer authorization, named actor, case, reason, exact resources, allowed actions, time limit and auditable expiry before any exceptional access. Verify expiry and review the access log with the approver.
- **Export and erasure** require identity and authority verification, workspace and purpose, retention and hold review, scoped selection, approval and audit. Deliver authorized exports through short-lived private access. For deletion revoke links, propagate to derivatives and subprocessors, preserve only permitted metadata, document backup expiry and reapply deletions on restore. Verify completion before acknowledging.
- **Job replay** starts with an authorized investigation of event ID, schema version, tenant, resource version, actor, attempts and inbox receipt. Resolve the cause, reconcile external status, recheck current permission, consent, suppression and quotas. Use the original idempotency key and bounded retry path. Record one logical effect or keep quarantined. Never erase deduplication state to force replay.
- **Quota and billing reconciliation** compares contracted plan version, usage reservations, settlements, refunds, unique event IDs, invoice period and provider-authoritative subscription state. Freeze disputed charges, reconcile stale or out-of-order events, record approved compensating entries and verify balances. Preserve history and existing customer records through a downgrade.

## Backup and recovery drill

M3 requires a real restore drill. M4 repeats it on approved staging. Configure encrypted backups at least daily, continuous WAL archiving for point-in-time recovery, object versions, protected key recovery, retention controls and failure alerts. Include the identity mapping, schema and configuration needed to recover. Keep backup permissions separate from application roles. A daily copy cannot demonstrate one-hour recovery point capability.

1. Record UTC incident time, target recovery point, backup identifier, checksums and expected tenant counts, audit range, object references and event boundaries. Stop writes if integrity is at risk.
2. Restore into a new isolated environment with outbound networking, provider callbacks, scheduled work and billing disabled. Verify backup integrity, replay logs to the chosen point and restore matching private objects. Never overwrite the source.
3. Check schema history, role separation, forced RLS, composite references, per-tenant counts, audit continuity, sign-in, negative access and object ownership. Reapply revocations and privacy requests since the recovery point. Reconcile outbox, inbox, usage and uncertain external effects before any worker restart.
4. Record elapsed time to validated service and gap between incident and last recovered committed change. Compare to proposed RTO ≤4 h and RPO ≤1 h. Retain sanitized evidence and failures. No recovery target is proven until measured. Require explicit approval for any cutover and separate controlled disposal of the rehearsal copy.
