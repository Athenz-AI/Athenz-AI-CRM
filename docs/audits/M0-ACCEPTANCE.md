# M0 acceptance · 27 December 2026

**PASS for the M0 code gate at 1077a6e.** No prior milestone regressions. Production authorization not requested. Review covers CRM-001, 002, 018 and 019 foundations only. The full epics remain open.

## Implementation and environment

Application revision `5f797a1905fe42352608dea7d07c8c7ba85a2dca`. Local Arch Linux, OpenJDK 21.0.13.1, Maven wrapper 3.10.0, Spring Boot 4.2.1, Node 26.14.0, Docker 29.10.1, Compose 5.8.1, PostgreSQL 18.7, Keycloak 26.8.4, SeaweedFS 4.59, React 19.3.1 and Playwright 1.66.1 Chromium. Synthetic users and records only. Local containers use digest-pinned images. Database tests use a separate database and grants equivalent to the local services.

|Task|Implementation and evidence|
|---|---|
|M0-001, 012|[Architecture](../architecture/SYSTEM_ARCHITECTURE.md), [data model](../architecture/DATA_MODEL.md), [threat model](../architecture/THREAT_MODEL.md), [operations](../engineering/OPERATIONS_RUNBOOK.md) and [provider decisions](../engineering/PROVIDER_APPROVALS.md). No provider applications submitted.|
|M0-002, 003|compose.yaml, infra/docker, scripts/local-check.sh, Flyway V1–V4. Real non-owner runtime login, restricted schema grants, signed S3 CRUD probes, anonymous reads denied and issuer discovery verified.|
|M0-004, 005|Security, HttpBoundary, WorkspaceService, LocalData, ConcurrencyIT, workspace.spec.ts. OIDC login, HttpOnly session, CSRF, logout, selection, two synthetic owners, replay and conflicting key reuse.|
|M0-006, 007|RoleTest checks six by six role pairs. WorkspaceIT.mutationPolicyOverHttp exercises both invite and revoke for each pair. Lifecycle tests include wrong verified email, revoked and expired invitations, admin restrictions and revoked access. No platform-wide grants or client portal.|
|M0-008|Audit metadata inserted in the member transaction. SQL after integration checks member references, field-name allowlist and row version against audit count. WorkspaceIT covers rollback and forbidden direct manipulation.|
|M0-009|WorkspaceController, packages/api-contract/openapi.json, contract.py, contract.test.tsx, HttpBoundaryTest and App.test.tsx. Bounded UUID pages, request IDs, body and session limits, errors, input and wire checks.|
|M0-010|WorkspaceIT and ConcurrencyIT, browser journey and private storage probes. Adversarial scenarios below.|
|M0-011|Makefile and .github/workflows/verify.yml. Hosted workflow passed at 1077a6e.|

## Independent review and remediation history

A separate agent performed a read-only review of ff8430f. The primary implementer ran verification and inspected evidence. This is an engineering review. An independent human security review remains required before commercial release.

|Remediation|Failure or gap|Correction and regression|
|---|---|---|
|M0-R01|First Java run lost classes during a concurrent clean, six unit errors. Initial API startup exited 1 and integration exited 1 with nine context errors during Keycloak startup.|Serialize builds and wait for healthy identity before running integration. Distinct working directories for clean checkout checks.|
|M0-R02|Jackson configuration rejected a legacy enum option. Nine context errors, integration exit 1. Subsequent MVC fixture omitted the request filter and returned 400 instead of 404, one of nine failed.|Validate the role name explicitly, reject numeric input, include the HTTP boundary and verify the request ID.|
|M0-R03|First signed storage PUT returned 500 because the Docker filesystem was low on space.|Use private project-local object directory under the developer UID. Probe signed write, read, anonymous denial and delete.|
|M0-R04|Browser creation initially returned 403. An additional axe run required a dedicated second browser context.|Preserve Host, initialize CSRF at login success and isolate browser contexts. Three consecutive E2E passes on the pre-paging implementation.|
|M0-R05|Clean clone at ff8430f passed bootstrap then failed verify-milestone with exit 2. Of 11 integration cases one asserted the wrong error text. PostgreSQL denied the forged audit write and explicitly named the restrictive policy.|Assert exact active_actor policy denial. Raw admin tests also require the named grant_admin denial.|
|M0-R06|Reviewer identified broad direct SQL rights for administrators and gaps in HTTP coverage.|V4 restricts administrator grant and revoke. rawAdminCannotGrantOrRemoveAdmin, invitationLifecycle and mutationPolicyOverHttp pass at f53e9b3.|
|M0-R07|Reviewer identified inaccessible records after 100 entries, misleading expired status, stale dev-server reuse and insufficient contract checks. One new component test initially lacked the jsdom dialog API.|Add exclusive cursors and focus selection, explicit EXPIRED state, isolated browser server and Zod shape checks. Test dialog shim is restricted to jsdom. Playwright uses native dialogs.|

## Adversarial outcomes

- Unknown or unverified caller was denied. Forged tenant header did not change membership discovery. Foreign paths and member IDs returned 404. Unknown body tenant fields and numeric roles returned 400. Missing CSRF returned 403. A 16,385 byte payload returned 413. Session limit and absolute expiry were tested with a fixed clock.
- Direct SQL as crm_app saw zero rows without context. A wrong workspace context without membership returned zero team rows, and inserting a forged audit entry failed under active_actor. A foreign member reference failed the composite FK. A single pooled connection reused after rollback had no residual context. Removed actors could not replay acceptance or perform a delayed service read. This checks the authorization boundary for future jobs. No durable worker exists yet.
- Parallel transactions using the same provisioning key returned one workspace ID. A changed payload was refused. Rolled-back invitations left no membership. Expired and withdrawn invitations failed to activate. Admin-to-admin writes were refused in both SQL and HTTP checks. Paging over 101 synthetic memberships and workspaces returned a disjoint second page with one result.
- Health and storage checks used real local containers. Anonymous object listing and direct object reads returned 403. The signed synthetic write/read/delete cycle succeeded. Tenant-owned attachment authorization is deferred to M2.

## Incomplete product scope

No sales records, pipeline, tasks, CSV, records search, evidence ingestion, proposal/PDF, delivery handoff, dashboards, audit reader, consent workflow, AI, entitlements, communications, billing, calendars, routing, workflows or partner delegation. Invitations use manual sharing and expire in 48 hours. No live emails or charges. Browser sign-out is local. No general worker, service credentials for external API users or production infrastructure. Performance, availability, PITR, recovery, provider verification, AI quality, manual accessibility review, backend dependency and image scans, production MFA, privacy/legal review, pilots and founder acceptance remain unverified. No commercial or security certification. No approved exceptions.

## Verification ledger

Commands ran locally from a dedicated clone under `.local/clean`, with `COMPOSE_PROJECT_NAME=athenz-m0-check` and `CI=true`. The clone started with new Compose volumes, object directory and credentials. Maven, npm, Docker images and Chromium could use host caches. No existing local database was reset. The clone was fast-forwarded after fixes to test populated upgrades. Each integration run separately creates an empty database for all migrations.

|Revision and command|Exit|Pass / fail / skip|Observed evidence|
|---|---:|---|---|
|ff8430f · make bootstrap|0|2 / 0 / 0 setup checks|LocalData migration and seed, service health and S3 checks|
|ff8430f · make verify-milestone|2|19 / 1 / 0 Java, web not reached|M0-R05 above|
|f53e9b3 · scripts/integration.sh|0|28 / 0 / 0 Java|V1–V4 on empty database, audit invariants|
|5f797a1 · make migrate seed-demo|0|2 / 0 / 0 setup checks|V3 to V4 with existing synthetic tenants, idempotent seed|
|5f797a1 · make verify-milestone|0|44 / 0 / 0|9 Java unit, 19 integration, 10 component, 5 web contract, 1 browser|

The final run also passed javac warning checks, shell syntax, Biome, strict TypeScript, OpenAPI drift checks, packaged API, SPA build, private storage and redaction checks. npm audit reported zero vulnerabilities. JaCoCo measured 185/192 Java lines (96.35%) and 70/81 branches (86.42%) across all instrumented application classes. No frontend coverage percentage measured. The SPA build warned about dependency-level use-client directives and the Java test runtime warned about dynamic agent attachment. Neither warning failed the build.

[Local evidence manifest](M0-local.json) records artifact paths relative to that clone, counts and hashes. Maven XML and coverage, Vitest and Playwright XML, desktop team.png and mobile.png remain locally in ignored output directories. The desktop capture shows the owner's live invitation and granted controls. The 390-pixel view shows a rep with no management controls. Keyboard login and axe assertions passed on tested sign-in and desktop invitation views. This is a single Chromium journey. The checks establish no conformance claim.

The initial local checkpoint closed with M0-011 blocked until a GitHub remote and hosted run were available. The GitHub follow-up below resolves that gate.

Development stack restored after the isolated run. `scripts/local-check.sh` and `make migrate seed-demo` exited 0 on the original stack. Started `make dev` and checked the workspace HTML title, readiness UP and anonymous session denial (401) through the web proxy. The temporary Compose services are stopped.

## GitHub and storage follow-up

- `4f892a3` moved active data and tooling to the workstation's /mnt/D checkout. All 44 local tests passed. Restore checks on the copied local state matched workspace, member and audit counts. PostgreSQL warned about orphaned files for a dropped temporary test database on the NTFS3 mount.
- [First GitHub Actions run](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52140292065) completed clean bootstrap, browser system dependency setup, lint and type checks. The integration script stopped with `unknown flag: --wait` on `docker compose start`. The M0 test suite did not finish.
- `1077a6e` uses `docker compose up -d --no-recreate --wait`. This command returned 0 locally and both services reported healthy. [Retest on GitHub Actions](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52140704787).

GitHub run 52140704787 concluded **success** for `1077a6ea27cc9ef16d80bfbc8b406d97f4e6cead`. The downloaded `synthetic-m0-evidence` artifact contains 9 Java unit, 19 integration, 15 web component and contract, and 1 Playwright case. All 44 passed with zero failures or skips. JaCoCo reported 185/192 lines and 70/81 branches. The M0 code gate is verified. M1 can begin with CRM-003 manual lead intake. Founder and production approvals remain separate.
