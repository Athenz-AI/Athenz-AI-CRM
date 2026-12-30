# Requirement traceability

**LIVE-VOICE** · Local calls use neural speech and a smaller live model when installed. Busy responses retry automatically. The host can test the agent privately with a desktop or phone microphone. With guest permission, the host can enable spoken English replies for approved calls, interrupt playback and resume human conversation. See [checks](../audits/LIVE-VOICE.md).

**OUTREACH · Tested locally.** Published guest page and verified two-browser voice flow. Approval-triggered Gmail submission tested with a simulated provider. Live mailbox consent and configuration remain outstanding. See [checks](../audits/OUTREACH.md).

**LOCAL-AI · Tested locally.** Six local AI workflows share job scheduling, personal review history, approved wording and export. Gmail delivery and live calls remain disconnected. See [checks](../audits/LOCAL-AI.md).

**STUDIO-AGENTS · Tested locally.** Six rule-based review modes for current-page enquiries and deals. See [checks](../audits/STUDIO-AGENTS.md).

**EMAIL-PREVIEW · Tested locally.** Review due follow-up templates for leads on the current page. Gmail delivery remains deferred. See [preview checks](../audits/EMAIL-PREVIEW.md).

**STUDIO-01 · Tested locally.** Optional project intake, editable conversion defaults and delivery tracking for won deals. See [Studio checks](../audits/STUDIO.md).

**UI-ACCOUNT · TESTED locally.** The header avatar exposes the current account, workspace and role. Settings and logout share the existing application actions. See [review](../audits/ATHENZ-IDENTITY.md).

**AUTH-GOOGLE-02 · Local regression.** Reject missing or false verification, refresh a linked identity on verified Google sign-in and distinguish session denial from a connection failure. See [checks](../audits/GOOGLE-LOGIN.md).

**AUTH-GOOGLE · TESTED locally.** Persist the optional local flag across restarts, offer the Google shortcut only when enabled, preserve the existing issuer and verified-email checks, and route through the fixed broker. See [evidence](../audits/GOOGLE-LOGIN.md).

**UI-ATHENZ · TESTED locally.** Preserve real OIDC, keyboard navigation, responsive record views and workspace switching across the identity update. See [checks](../audits/ATHENZ-IDENTITY.md) and the mobile disclosure regression in workspace.spec.ts.

**OPS-CF-01 · TESTED locally.** The public shell must keep /v1/session private. Production startup must reject unsafe roles and unverified database TLS. ReleaseSettingsTest, workspace.spec.ts and scripts/release-smoke.sh cover these controls through V13. See [evidence](../audits/CLOUDFLARE.md).

[Blueprint §9](Athenz_AI_CRM_Market_Research_and_Developer_Blueprint.md#9-developer-requirements-and-acceptance-criteria) supplies the full acceptance criteria. [Tasks](../../TASKS.md) share these IDs. Each row is a sub-story. All rows for an epic and its affected regression paths must pass before closing it. Module and schema names, HTTP paths, UI surfaces and tests are targets until supported by evidence. Record the exact migration, test method and artifact when delivered.

DEFERRED means scheduled beyond the active gate. BLOCKED means evidence is outstanding for this gate. IMPLEMENTED requires code review, TESTED requires observed passing evidence. APPROVED_EXCEPTION requires named authorization, date, scope and safety rationale. No exceptions recorded. Paths use the /v1 prefix. Evidence references below resolve under `docs/audits/` and are expected locations until a report exists.

## Frontend follow-up

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-001–005, CRM-007 UI|UI-001|Keycloak sign-in, custom fields, pipelines, flowing SVG waves behind matching glass CRM pages, sticky rounded header, reflective glass navigation and dialogs, member filtering, record search, animated sorting and reduced motion|App.tsx, Leads.tsx, Customers.tsx, Access.tsx, RecordControls.tsx, styles.css, Waves.tsx, workspace.css|App.test.tsx sidebar regression and Playwright hover, pin, workspace, lifecycle and layout tests|CRM-UI.md|TESTED|

## M0

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-019 API|M0-001|Architecture, threat model and traceability|docs/architecture, ROADMAP, REQUIREMENTS|Check every CRM ID and gate against both sources|M0-ACCEPTANCE.md|IMPLEMENTED|
|CRM-001 identity/tenant|M0-002|Local identity, database and private object store|compose.yaml, infra, .env.example|Bootstrap from clean inputs, verify versions and private defaults|M0-ACCEPTANCE.md|TESTED|
|CRM-001 identity/tenant|M0-003|Tenant schema, constraints and role separation|Flyway V1–V4|Real PostgreSQL migration, runtime role rejects foreign links and missing context|M0-ACCEPTANCE.md|TESTED|
|CRM-001 identity/tenant|M0-004|OIDC sign-in, workspace selection and logout|/v1/session, workspace shell|Reject unverified identity, invalid session and missing CSRF, invalidate logout|M0-ACCEPTANCE.md|TESTED|
|CRM-001 identity/tenant|M0-005|Create workspace and establish owner|POST /v1/workspaces, create form|Retry returns original ID, changed payload conflicts, owner sees only authorized workspaces|M0-ACCEPTANCE.md|TESTED|
|CRM-002 roles|M0-006|Team policy and invitation|GET /v1/workspaces/{id}/members?q= and POST /v1/workspaces/{id}/members, team settings|Check owner, admin, manager, rep, delivery and read-only matrix, deny implicit operator access|M0-ACCEPTANCE.md|TESTED|
|CRM-001 identity/tenant|M0-007|Accept verified invitation and revoke access|POST /v1/workspaces/{id}/accept, DELETE /v1/workspaces/{id}/members/{member}, team settings|Deny wrong identity, revoked invite and stale session after removal|M0-ACCEPTANCE.md|TESTED|
|CRM-018 audit|M0-008|Append change metadata atomically|V1__foundation.sql, WorkspaceService|Check tenant, actor, operation, resource, UTC time, request ID and redacted field names, rollback leaves no event|M0-ACCEPTANCE.md|TESTED|
|CRM-019 API|M0-009|API contract and request safety|WorkspaceController, OpenAPI, web client|Validate inputs and response schema, stable code/message/request_id, retry scope, bounded requests and redacted logs|M0-ACCEPTANCE.md|TESTED|
|CRM-002 roles|M0-010|Two synthetic workspaces and authorization regression|WorkspaceIT, database and UI fixtures|Forge path, body, header, ID and search scope, test deny on pool reuse, rollback and delayed job after revocation|M0-ACCEPTANCE.md|TESTED|
|CRM-019 API|M0-011|CI and clean installation|Makefile, CI workflow, health and readiness|Clean bootstrap then lint, types, schema checks, build, unit, integration and browser tests, retain machine reports|M0-ACCEPTANCE.md|TESTED|
|CRM-001 identity/tenant|M0-012|Operational controls|OPERATIONS_RUNBOOK.md, PROVIDER_APPROVALS.md|Review migration, restore, rollback and access checklist with external approvals pending|M0-ACCEPTANCE.md|IMPLEMENTED|

## M1

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-003 lead intake|M1-001|Manual lead intake|Flyway V5, LeadService, /v1/workspaces/{id}/leads, workspace Leads view|Validate source, channel, permission basis and verification independently, never infer consent|M1-ACCEPTANCE.md|TESTED|
|CRM-004 data quality|M1-002|Normalize and identify lead candidates|Flyway V5–V6, LeadService, duplicate review endpoint and UI|Preserve originals, test email, domain, E.164, shared numbers, exact and fuzzy matches|M1-ACCEPTANCE.md|TESTED|
|CRM-004 data quality|M1-003|Explicit survivor selection|Flyway V7, lead merge endpoint, survivor confirmation UI and audit|Require confirmation, preserve canonical ID, references, timeline and audit in one transaction|M1-ACCEPTANCE.md|TESTED|
|CRM-005 customer records|M1-004|Lead, account and contact lifecycle|V8–V9, Leads, Accounts and Contacts UI, `/v1/workspaces/{id}/{leads,accounts,contacts}`|Create, edit, archive, filter and paginate, show unassigned records to authorized users|M1-ACCEPTANCE.md|TESTED|
|CRM-005 customer records|M1-007–009, M1-015–017|Deal lifecycle and record search|Deal list and detail, create, edit, archive, filtering and pagination|Check permissions, concurrency, archived state and search visibility across all record types|M1-ACCEPTANCE.md|DEFERRED|
|CRM-002 roles|M1-005|Team and object access|Team, RecordShare, assignment actions and controls|Test all roles for owned, shared, team and unassigned records with API 403 or opaque 404|M1-ACCEPTANCE.md|TESTED|
|CRM-005 customer records|M1-006|Typed custom fields|CustomFieldDefinition and Value, settings and detail|Validate required fields, types, options, definition versions and tenant links|M1-ACCEPTANCE.md|TESTED|
|CRM-007 pipelines|M1-007|Configure multiple pipelines|Pipeline, Stage, /v1/pipelines, settings|Validate order, names, probabilities and stage rules, seed synthetic agency stages|M1-ACCEPTANCE.md|TESTED|
|CRM-006 conversion|M1-008|Qualify and convert|V14, /v1/workspaces/{id}/leads/{lead}/qualification and /conversion, lead card|Concurrent retries yield one account/contact/deal set and history, injected failure rolls back, reject foreign links|M1-ACCEPTANCE.md|TESTED|
|CRM-007 pipelines|M1-009|Move deal atomically|StageHistory, PATCH /v1/deals/{id}, table and keyboard Kanban|Stale version conflicts, won needs amount, ISO currency and date, lost needs reason, preserve history|M1-ACCEPTANCE.md|TESTED|
|CRM-008 activities|M1-010|Timeline and activities|Activity, record detail|Log note, call and meeting with actor, timestamp and scoped links|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-008 activities|M1-011|Assigned follow-up|Task, /v1/tasks, queue and Home|Check priority, type, dated action, completion, overdue state and audited reassignment|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-009 import/export|M1-012|CSV mapping and dry run|ImportJob, /v1/imports, preview|Test encoding, limits, mapping, row errors, duplicates and counts before commit|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-003 lead intake|M1-013|Background CSV intake|ImportJob, outbox and inbox, import progress|Process 10k rows, verify provenance and row errors, cancel and retry without duplicate effects|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-009 import/export|M1-014|Policy-limited export|/v1/exports, export action|Verify permitted columns and rows, neutralize spreadsheet formulas and audit each export|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-010 search|M1-015|Scoped lookup|Search indexes, global search and recent views|Search names, email, domain and deal title, check filters, suggestions, counts and empty states|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-018 audit|M1-016|Sales audit coverage|AuditLog, sales transactions|Reconcile conversion, export, merge, assignment and stage events with redacted changes|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-019 API|M1-017|Stable filtered paging|v1 collections, cursors and table controls|Reject forged and foreign cursors, bound page sizes, verify rate limits and stable ordering|PHASE-3-CORE-CRM.md|CODE_READY|
|CRM-004 data quality|M1-018|Contact duplicate candidates|Contact normalized indexes and candidate review|Verify shared contact identifiers, exact and near company matches, visibility and preserved originals|PHASE-3-CORE-CRM.md|CODE_READY|

## M2

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-011 audit evidence|M2-001|Capture authorized observations|AuditEvidence, evidence tab|Require method, URL, type, capture time, provenance, permission and status, label estimates separately|M2-ACCEPTANCE.md|DEFERRED|
|CRM-011 audit evidence|M2-002|Private evidence attachment|Attachment metadata, upload and signed download|Check ownership, size, MIME, scanning, expiry, revocation, outage and cross-tenant denial|M2-ACCEPTANCE.md|DEFERRED|
|CRM-012 proposal|M2-003|Template and service pricing|Proposal, LineItem, proposal editor|Allowlist variables, validate quantity, unit, currency, discounts, tax and precision boundaries|M2-ACCEPTANCE.md|DEFERRED|
|CRM-012 proposal|M2-004|Approve locked versions|ProposalVersion, /v1/proposals/{id}/versions, preview|Preserve expiry and evidence, prevent submitted edits, require explicit or verified acceptance|M2-ACCEPTANCE.md|DEFERRED|
|CRM-012 proposal|M2-005|Produce authorized PDF|Private PDF object, download action|Compare rendered lines and totals with snapshot, reject wrong tenant and expired link|M2-ACCEPTANCE.md|DEFERRED|
|CRM-013 handoff|M2-006|Won event consumer|Handoff, tasks, outbox and inbox, delivery checklist|Crash, retry and reopen produce one scope, contacts, price, risks, owner, dates and task set, expose failure and explicit correction|M2-ACCEPTANCE.md|DEFERRED|
|CRM-014 dashboard|M2-007|Scoped measures|/v1/reports/pipeline, Home and Reports|Reconcile open stage totals, close-date wins, source, conversion, win rate, stale deals and overdue tasks by timezone, archive and currency|PHASE-4-CUSTOMER-LAUNCH.md|CODE_READY|
|CRM-015 privacy|M2-008|Purpose and channel policy|Consent, Suppression, record preferences|Deny on missing permission, opt-out and stale authorization, verify revocation history|PHASE-4-CUSTOMER-LAUNCH.md|CODE_READY|
|CRM-015 privacy|M2-009|Manual communications|Conversation, Message, Inbox and timeline|Distinguish manually logged activity from delivery, restrict body access and expose disconnected state|M2-ACCEPTANCE.md|DEFERRED|
|CRM-015 privacy|M2-010|Privacy requests|Request and retention records, settings|Authorize export and erasure, minimize retained audit data and document backup expiry|PHASE-4-CUSTOMER-LAUNCH.md|CODE_READY|
|CRM-018 audit|M2-011|Audit review|AuditLog, admin view|Verify role and privacy changes, deny cross-tenant admin access and body leakage|PHASE-4-CUSTOMER-LAUNCH.md|CODE_READY|
|CRM-019 API|M2-012|API access scopes|Credential grants, v1 exports and download routes|Check rotation, expiry, least privilege, contract compatibility and rate limits|M2-ACCEPTANCE.md|DEFERRED|

## M3

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-017 entitlements|M3-001|Versioned plans|Plan, Entitlement, Subscription, usage settings|Seed test-only INR minor units, caps and credit rates, verify upgrade and downgrade retain records|M3-ACCEPTANCE.md|DEFERRED|
|CRM-017 entitlements|M3-002|Reserve and settle usage|UsageEvent, /v1/usage, usage panel|Race quota reservations, reject excess with actionable error, reconcile duplicate settlement and refund|M3-ACCEPTANCE.md|DEFERRED|
|CRM-016 AI assist|M3-003|Retrieve authorized context|AI gateway, /v1/deals/{id}/suggestions, record panel|Verify minimum selected evidence, tenant and role, timeout, budget and AI-off core operation|M3-ACCEPTANCE.md|DEFERRED|
|CRM-016 AI assist|M3-004|Review structured suggestions|Suggestion references, review panel|Test summary, next action and proposal/outreach draft, missing information, edit, reject, approve and no automatic side effects|M3-ACCEPTANCE.md|DEFERRED|
|CRM-016 AI assist|M3-005|Evaluate safety and usefulness|tests/ai-eval, deterministic prioritization and scoring explanation|≥200 cases, include injection and contradictions, measure policy, evidence, uncertainty, latency and cost, separate human ratings|M3-ACCEPTANCE.md|DEFERRED|
|CRM-019 API|M3-006|Backup and isolated recovery|Backup and restore scripts, monitoring dashboards|Restore and verify tenant, audit, job and login integrity, record recovery time and data gap, alert on queue lag|M3-ACCEPTANCE.md|DEFERRED|

## M4

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-020 email|M4-001|Gmail authorization|Connector, mailbox settings|Verify minimal scopes, OAuth state, encrypted token, revocation, expiry and disconnect|M4-ACCEPTANCE.md|DEFERRED|
|CRM-020 email|M4-002|Incremental mailbox sync|Conversation and Message provider keys, Inbox|Deduplicate threads, reconcile cursor and enforce linked-contact and private reply visibility|M4-ACCEPTANCE.md|DEFERRED|
|CRM-021 WhatsApp|M4-003|Official WhatsApp setup|Connector, template settings and Inbox|Bind approved account and templates, handle unmatched replies and delivery/read events|M4-ACCEPTANCE.md|DEFERRED|
|CRM-019 API|M4-004|Webhook ingress|WebhookEvent, /v1/connectors/{provider}/webhook|Verify raw signature, timestamp, account binding, replay and stale event handling|M4-ACCEPTANCE.md|DEFERRED|
|CRM-015 privacy|M4-005|Permitted sends|Message status, /v1/messages/{id}/send, Inbox|Recheck consent and recipient, bound rates, separate acceptance and delivery, reconcile unknown results without blind retry|M4-ACCEPTANCE.md|DEFERRED|
|CRM-022 workflows|M4-006|Declarative rules|Workflow, rule editor and preview|Validate typed lead-created, stage-changed and task-due triggers, conditions and allowed actions|M4-ACCEPTANCE.md|DEFERRED|
|CRM-022 workflows|M4-007|Durable execution|Run, Step, execution history|Bound loops, backoff and retries, recheck permissions and suppression, audit dead-letter replay|M4-ACCEPTANCE.md|DEFERRED|
|CRM-023 routing|M4-008|Assignment routing|Assignment state, team settings and unassigned queue|Verify concurrent round robin by service and availability, manual overrides and no eligible seller|M4-ACCEPTANCE.md|DEFERRED|
|CRM-026 commercial|M4-009|Sandbox checkout|Subscription and receipt, onboarding and checkout|Verify selected plan, trial boundaries, signed replay, stale cancellation, failed payment grace and read-only behavior|M4-ACCEPTANCE.md|DEFERRED|
|CRM-017 entitlements|M4-010|Metered account lifecycle|Usage ledger, invoice preview and history|Verify period, taxes, credits, hard caps, authorized overages, alerts, downgrade and provider reconciliation|M4-ACCEPTANCE.md|DEFERRED|
|CRM-018 audit|M4-011|Connector and billing audit|AuditLog, admin events|Test change metadata, unlink, replay and support access without sensitive values|M4-ACCEPTANCE.md|DEFERRED|
|CRM-026 commercial|M4-012|Staging readiness|Deployment templates, portability and alerts|Drill onboarding, export, backup, recovery, incident response and least privilege, document legal and provider decisions|M4-ACCEPTANCE.md|DEFERRED|

## M5

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-020 email|M5-001|Outlook connection|Graph Connector, Inbox and settings|Repeat mailbox permission, cursor, expiry and delivery suite against approved sandbox|M5-ACCEPTANCE.md|DEFERRED|
|CRM-024 sequences|M5-002|Sequence scheduling|Sequence steps, schedule and cancel controls|Test timezone and business hours, delays, cancellation, reply, opt-out, bounce, complaint, rate cap and final recheck|M5-ACCEPTANCE.md|DEFERRED|
|CRM-025 forms/calendar|M5-003|Public capture|Form token, capture route and consent notice|Test validation, abuse limits, provenance, revocation and scoped destination|M5-ACCEPTANCE.md|DEFERRED|
|CRM-025 forms/calendar|M5-004|Calendar booking|Calendar links, booking controls|Verify conflicts, timezone changes, retries and visible manual fallback|M5-ACCEPTANCE.md|DEFERRED|
|CRM-027 forecasting|M5-005|Forecast and team reports|Reports, forecast and source views|Reconcile weighted pipeline, aging, velocity and cohort conversion by currency, show formula and team scope|M5-ACCEPTANCE.md|DEFERRED|
|CRM-028 agency|M5-006|Delegated provisioning|Partner grants, workspace templates, agency settings|Revoke access in flight, prohibit implicit content sharing and cross-client aggregation|M5-ACCEPTANCE.md|DEFERRED|
|CRM-028 agency|M5-007|Guided migration and launch review|Import wizard, deployment and support drills|Verify tenant-specific migration, capture through billing E2E, independent security review, load, rollback, incident, export and founder evidence|M5-ACCEPTANCE.md|DEFERRED|

## M6

|Requirement and module|Task|Sub-story|Implementation surface|Verification target|Evidence|State|
|---|---|---|---|---|---|---|
|CRM-029 extensibility|M6-001|Custom objects|Schema definitions and relation editor|Validate typed relations, prohibit arbitrary SQL and code|M6-ACCEPTANCE.md|DEFERRED|
|CRM-029 extensibility|M6-002|App extensibility|App grants, scoped webhooks and settings|Test revocation, tenant scope and delivery isolation|M6-ACCEPTANCE.md|DEFERRED|
|CRM-030 enterprise|M6-003|Enterprise identity|SAML or OIDC federation, SCIM and admin settings|Verify provisioning, offboarding and session revocation|M6-ACCEPTANCE.md|DEFERRED|
|CRM-030 enterprise|M6-004|Enterprise policy|Field and retention policy, deployment controls|Verify field restrictions, retention and isolation per reviewed threat model|M6-ACCEPTANCE.md|DEFERRED|
