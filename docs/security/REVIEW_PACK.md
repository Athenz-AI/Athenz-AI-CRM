# Independent security review: scope and evidence

For an outside reviewer. The authors wrote this pack and their own tests are not an independent review.

## Scope

In scope: the CRM application and API, its PostgreSQL schema and roles, the Keycloak realm configuration, deployment, backup and monitoring scripts, and the build.

Out of scope unless the founder adds it: AI, live voice and Gmail (off in production), Cloudflare's own service, and staff devices.

Test on staging with synthetic data. The founder approves the target, dates and source addresses in writing. No denial-of-service testing on shared infrastructure.

## Questions we most want answered

1. Can one workspace read, change or infer anything in another, through the API, search totals, errors, timing, exports, imports or cursors?
2. Can a representative or manager see beyond their own, shared and team records?
3. Can the `crm_app` database role escape row-level security, given arbitrary SQL?
4. Are the `SECURITY DEFINER` functions safe against crafted input and search paths?
5. Can someone pass sign-in without a one-time code, reuse a session after sign-out or revocation, or fix a session?
6. Does erasure leave personal data anywhere, including logs, audit rows and drafts?
7. Can a CSV upload or export harm the server or the person who opens it?
8. Can an unsigned or older release be installed?

## Where to look

|Area|Start with|Our tests|
|---|---|---|
|Threats and accepted risks|`docs/architecture/THREAT_MODEL.md`|-|
|Tenant isolation|`V1` to `V5`, `V11`, `V20` migrations, `WorkspaceService`|WorkspaceIT, ConcurrencyIT, LeadIT|
|Role and record access|`AccessService`, row policies|AccessIT, SalesWorkIT role matrix|
|Definer functions|`grep "SECURITY DEFINER"` in the migrations|Direct SQL denials across the integration suites|
|Sessions, CSRF, limits, headers|`HttpBoundary`, `Security`, `AddressLimit`|HttpBoundaryTest, SafeDefaultsIT, staging smoke test|
|Opt-outs and background jobs|ADR 0016 and 0017|OptOutIT, JobIT|
|Files|`ImportService`, `DataService`|ImportIT|
|Erasure, closure, export|`V25`, `PrivacyService`|PrivacyIT, which scans every table for traces|
|Sign-in|`scripts/identity.py`|Staging rehearsal|
|Releases, secrets, backups|`scripts/deploy.sh`, `rotate-secret.sh`, `restore.sh`|Staging rehearsal, recovery drill|

## Known weaknesses

- The application holds one database login for all customers. Code execution in the application would defeat row-level security.
- Sessions, sign-in counters and the cursor key live in memory on one host.
- Opt-out digests are plain hashes. Someone who already knows an address can test for it.
- Backups keep erased data for up to 30 days.
- The audit log lives in the same database as the data. A database administrator could change it.
- Anyone with the backup certificate can write a forged backup, though not read one.
- Workspace names are visible to every member, and an invited address learns that the workspace exists.
- The source repository has been publicly readable, including its audit notes.

## What we need back

Findings with severity and steps to reproduce, a retest after fixes, and a letter that names the commit reviewed. Fix critical and high findings before the first customer.
