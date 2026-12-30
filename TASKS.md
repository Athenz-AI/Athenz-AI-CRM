# Engineering tracker

**PROD-3 · CODE READY.** M1-010 to M1-018 are built and tested. Independent M1 audit outstanding. See [audit](docs/audits/PHASE-3-CORE-CRM.md).

**PROD-2 · CODE READY.** Staging and operations tooling, rehearsed locally. Real staging is outstanding. See [report](docs/audits/PHASE-2-STAGING.md).

**PROD-1 · CODE READY.** 1A opt-outs, 1B durable jobs, 1C backup and restore, 1D list performance and 1E safe defaults. See [audit](docs/audits/PHASE-1-INTERNAL-BLOCKERS.md).

**PROD-0 · PASS.** Baseline measured and the coverage failure fixed. See [audit](docs/audits/PHASE-0-BASELINE.md). Work order follows [ADR 0015](docs/architecture/ADR/0015-production-order.md).

**LIVE-VOICE** · Local calls use neural speech and a smaller live model when installed. Busy responses retry automatically. The host can test the agent privately with a desktop or phone microphone. With guest permission, the host can enable spoken English replies for approved calls, interrupt playback and resume human conversation. See [checks](docs/audits/LIVE-VOICE.md).

**OUTREACH · Tested locally.** Published guest page and verified two-browser voice flow. Approval-triggered Gmail submission tested with a simulated provider. Live mailbox consent and configuration remain outstanding. See [checks](docs/audits/OUTREACH.md).

**LOCAL-AI · Tested locally.** Six local AI workflows share job scheduling, personal review history, approved wording and export. Gmail delivery and live calls remain disconnected. See [checks](docs/audits/LOCAL-AI.md).

**STUDIO-AGENTS · Tested locally.** Six rule-based review modes for current-page enquiries and deals. See [checks](docs/audits/STUDIO-AGENTS.md).

**EMAIL-PREVIEW · Tested locally.** Review due follow-up templates for leads on the current page. Gmail delivery remains deferred. See [preview checks](docs/audits/EMAIL-PREVIEW.md).

**STUDIO-01 · Tested locally.** Optional project intake, editable conversion defaults and delivery tracking for won deals. See [Studio checks](docs/audits/STUDIO.md).

**UI-ACCOUNT · Locally tested.** Make the avatar actionable and verify sign-out from the account menu. See [review](docs/audits/ATHENZ-IDENTITY.md).

**AUTH-GOOGLE-02 · Recovery.** Require verified Google claims on sign-in and provide a fresh login path after a forbidden session. See [checks](docs/audits/GOOGLE-LOGIN.md).

**AUTH-GOOGLE · Locally tested.** Add optional brokered sign-in. Local client activation reached the Google sign-in screen. Interactive login and staging acceptance remain open. See [evidence](docs/audits/GOOGLE-LOGIN.md).

**UI-ATHENZ · Verified locally.** Apply the light ATHENZ identity to all six workspace sections and both sign-in surfaces. See [review](docs/audits/ATHENZ-IDENTITY.md).

**OPS-CF-01 · Locally verified.** Bundle the CRM, isolate migration privileges and exercise a single private origin. Cloudflare staging and recovery evidence remain open. See [checks](docs/audits/CLOUDFLARE.md).

See [roadmap](ROADMAP.md) for gate criteria and [matrix](docs/product/REQUIREMENTS.md) for migration, module, endpoint, UI, test and report targets keyed by task ID. Dependencies are local task numbers in addition to every prior milestone gate. Implementation may start after predecessor implementation. Acceptance requires predecessor verification. M6 also needs founder approval. Track remediations as new rows and preserve failed evidence.

## Frontend follow-up

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|UI-001|CRM-001–005, CRM-007|P1|M1-007|Sign-in, pipelines, custom fields, flowing SVG waves, reflective glass navigation across CRM pages, responsive directory, record search, animated sorting and form transitions|Keep drafts during resize, clear scoped data on workspace change and verify long values|Lost form state or workspace ambiguity|VERIFIED|

## M0

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M0-001|CRM-019|P0|-|Architecture, threat model and traceability|Check every CRM ID and gate against both sources|Lost requirements|CODE_READY|
|M0-002|CRM-001|P0|001|Local identity, database and private object store|Bootstrap from clean inputs, verify versions and private defaults|Exposed secrets|VERIFIED|
|M0-003|CRM-001|P0|002|Tenant schema, constraints and role separation|Real PostgreSQL migration, runtime role rejects foreign links and missing context|RLS bypass|VERIFIED|
|M0-004|CRM-001|P0|003|OIDC sign-in, workspace selection and logout|Reject unverified identity, invalid session and missing CSRF, invalidate logout|Session reuse|VERIFIED|
|M0-005|CRM-001|P0|004|Create workspace and establish owner|Retry returns original ID, changed payload conflicts, owner sees only authorized workspaces|Duplicate tenant|VERIFIED|
|M0-006|CRM-002|P0|005|Team policy and invitation|Check owner, admin, manager, rep, delivery and read-only matrix, deny implicit operator access|Privilege escalation|VERIFIED|
|M0-007|CRM-001|P0|006|Accept verified invitation and revoke access|Deny wrong identity, revoked invite and stale session after removal|Stale access|VERIFIED|
|M0-008|CRM-018|P0|005|Append change metadata atomically|Check tenant, actor, operation, resource, UTC time, request ID and redacted field names, rollback leaves no event|PII exposure|VERIFIED|
|M0-009|CRM-019|P0|005|API contract and request safety|Validate inputs and response schema, stable code/message/request_id, retry scope, bounded requests and redacted logs|Contract drift|VERIFIED|
|M0-010|CRM-002|P0|007|Two synthetic workspaces and authorization regression|Forge path, body, header, ID and search scope, test deny on pool reuse, rollback and delayed job after revocation|Cross-tenant disclosure|VERIFIED|
|M0-011|CRM-019|P0|008,009,010|CI and clean installation|Clean bootstrap then lint, types, schema checks, build, unit, integration and browser tests, retain machine reports|Nonreproducible builds|VERIFIED|
|M0-012|CRM-001|P0|002|Operational controls|Review migration, restore, rollback and access checklist with external approvals pending|Unavailable providers|CODE_READY|

### M0 remediation and verification

See [M0 acceptance](docs/audits/M0-ACCEPTANCE.md) for the code, tests and failure history for each task. M0-011 passed hosted CI at 1077a6e.

|Task|Parent|Regression or check|State|
|---|---|---|---|
|M0-R01|M0-011|Serialize builds and wait for identity health|VERIFIED|
|M0-R02|M0-009|Reject numeric roles and run MVC with request boundary|VERIFIED|
|M0-R03|M0-002|Move synthetic storage and exercise signed lifecycle|VERIFIED|
|M0-R04|M0-004|Preserve Host, establish CSRF at login and isolate browser contexts|VERIFIED|
|M0-R05|M0-008|Require the named active_actor policy denial|VERIFIED|
|M0-R06|M0-006|Protect administrative grants in SQL and verify HTTP role pairs|VERIFIED|
|M0-R07|M0-009|Test multi-page navigation, expiry state and response contract|VERIFIED|

## M1

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M1-001|CRM-003|P0|-|Manual lead intake|Validate source, channel, permission basis and verification independently, never infer consent|Bad provenance|VERIFIED|
|M1-002|CRM-004|P0|001|Normalize and identify lead candidates|Preserve originals, test email, domain, E.164, shared numbers, exact and fuzzy matches|False positives|VERIFIED|
|M1-003|CRM-004|P0|002|Explicit survivor selection|Require confirmation, preserve canonical ID, references, timeline and audit in one transaction|Data loss|VERIFIED|
|M1-004|CRM-005|P0|001|Lead, account and contact lifecycle|Create, edit, archive, filter and paginate, show unassigned records to authorized users. Deal lifecycle follows M1-007–009.|Lost updates|VERIFIED|
|M1-005|CRM-002|P0|004|Team and object access|Test all roles for owned, shared, team and unassigned records with API 403 or opaque 404|Overbroad grants|VERIFIED|
|M1-006|CRM-005|P0|004|Typed custom fields|Validate required fields, types, options, definition versions and tenant links|Invalid values|VERIFIED|
|M1-007|CRM-007|P0|004|Configure multiple pipelines|Validate order, names, probabilities and stage rules, seed synthetic agency stages|Invalid pipeline|VERIFIED|
|M1-008|CRM-006|P0|005,007|Qualify and convert|Concurrent retries yield one account/contact/deal set and history, injected failure rolls back, reject foreign links|Orphan records|VERIFIED|
|M1-009|CRM-007|P0|008|Move deal atomically|Stale version conflicts, won needs amount, ISO currency and date, lost needs reason, preserve history|Inconsistent close|VERIFIED|
|M1-010|CRM-008|P0|004|Timeline and activities|Log note, call and meeting with actor, timestamp and scoped links|Invisible attribution|CODE_READY|
|M1-011|CRM-008|P0|010|Assigned follow-up|Check priority, type, dated action, completion, overdue state and audited reassignment|Missed tasks|CODE_READY|
|M1-012|CRM-009|P0|002,006|CSV mapping and dry run|Test encoding, limits, mapping, row errors, duplicates and counts before commit|Unsafe ingestion|CODE_READY|
|M1-013|CRM-003|P0|012|Background CSV intake|Process 10k rows, verify provenance and row errors, cancel and retry without duplicate effects|Partial replay|CODE_READY|
|M1-014|CRM-009|P0|005|Policy-limited export|Verify permitted columns and rows, neutralize spreadsheet formulas and audit each export|Exfiltration|CODE_READY|
|M1-015|CRM-010|P0|005|Scoped lookup|Search names, email, domain and deal title, check filters, suggestions, counts and empty states|Metadata leak|CODE_READY|
|M1-016|CRM-018|P0|008,014|Sales audit coverage|Reconcile conversion, export, merge, assignment and stage events with redacted changes|Audit gaps|CODE_READY|
|M1-017|CRM-019|P0|015|Stable filtered paging|Reject forged and foreign cursors, bound page sizes, verify rate limits and stable ordering|Scope replay|CODE_READY|
|M1-018|CRM-004|P0|002,004|Contact duplicate candidates|Retain original contact values, test contact and cross-record matching without leaking hidden records|False positives and metadata leak|CODE_READY|

### Frontend remediation checkpoint

|Task|Scope|Dependency|Deliverable|Acceptance test|State|
|---|---|---|---|---|---|
|UI-R01|Lead layout|M1-001 through M1-003 UI|Responsive lead cards, full-width duplicate review, shared button/status/value styles|Lint, unit tests, build, browser geometry/focus checks at six requested widths, before/after screenshots|VERIFIED; included in successful full `make verify-milestone` at the final UI synchronization revision.|
|UI-R02|Implemented screens|UI-R01|Shrinkable sign-in/form/team layout tracks and shared modal/form/row child sizing|Lint, unit tests, production build and targeted six-width browser check|VERIFIED; workspace/team journeys pass with the freshly started local API.|
|UI-R03|Lead identity/merge review|UI-R01|Two-line identities, truncated email, concise survivor action, copyable short IDs and labeled confirmation cards|Long-value browser test at six widths; copy, cancellation, confirmation, lint, unit tests and production build|VERIFIED; full gate also passes Axe and all existing browser journeys.|

## M2

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M2-001|CRM-011|P0|-|Capture authorized observations|Require method, URL, type, capture time, provenance, permission and status, label estimates separately|Fabricated evidence|NOT_STARTED|
|M2-002|CRM-011|P0|001|Private evidence attachment|Check ownership, size, MIME, scanning, expiry, revocation, outage and cross-tenant denial|Leaked files|NOT_STARTED|
|M2-003|CRM-012|P0|001|Template and service pricing|Allowlist variables, validate quantity, unit, currency, discounts, tax and precision boundaries|Mispricing|NOT_STARTED|
|M2-004|CRM-012|P0|003|Approve locked versions|Preserve expiry and evidence, prevent submitted edits, require explicit or verified acceptance|False acceptance|NOT_STARTED|
|M2-005|CRM-012|P0|002,004|Produce authorized PDF|Compare rendered lines and totals with snapshot, reject wrong tenant and expired link|Incorrect document|NOT_STARTED|
|M2-006|CRM-013|P0|004|Won event consumer|Crash, retry and reopen produce one scope, contacts, price, risks, owner, dates and task set, expose failure and explicit correction|Duplicate delivery|NOT_STARTED|
|M2-007|CRM-014|P0|006|Scoped measures|Reconcile open stage totals, close-date wins, source, conversion, win rate, stale deals and overdue tasks by timezone, archive and currency|Inflated metrics|NOT_STARTED|
|M2-008|CRM-015|P0|-|Purpose and channel policy|Deny on missing permission, opt-out and stale authorization, verify revocation history|Unauthorized contact|NOT_STARTED|
|M2-009|CRM-015|P0|008|Manual communications|Distinguish manually logged activity from delivery, restrict body access and expose disconnected state|False delivery|NOT_STARTED|
|M2-010|CRM-015|P0|008|Privacy requests|Authorize export and erasure, minimize retained audit data and document backup expiry|Over-retention|NOT_STARTED|
|M2-011|CRM-018|P0|010|Audit review|Verify role and privacy changes, deny cross-tenant admin access and body leakage|Operator overreach|NOT_STARTED|
|M2-012|CRM-019|P0|005,011|API access scopes|Check rotation, expiry, least privilege, contract compatibility and rate limits|Credential misuse|NOT_STARTED|

## M3

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M3-001|CRM-017|P0|-|Versioned plans|Seed test-only INR minor units, caps and credit rates, verify upgrade and downgrade retain records|Unapproved prices|NOT_STARTED|
|M3-002|CRM-017|P0|001|Reserve and settle usage|Race quota reservations, reject excess with actionable error, reconcile duplicate settlement and refund|Overspend|NOT_STARTED|
|M3-003|CRM-016|P0|002|Retrieve authorized context|Verify minimum selected evidence, tenant and role, timeout, budget and AI-off core operation|Context disclosure|NOT_STARTED|
|M3-004|CRM-016|P0|003|Review structured suggestions|Test summary, next action and proposal/outreach draft, missing information, edit, reject, approve and no automatic side effects|Invented facts|NOT_STARTED|
|M3-005|CRM-016|P0|004|Evaluate safety and usefulness|≥200 cases, include injection and contradictions, measure policy, evidence, uncertainty, latency and cost, separate human ratings|Unrated quality|NOT_STARTED|
|M3-006|CRM-019|P0|-|Backup and isolated recovery|Restore and verify tenant, audit, job and login integrity, record recovery time and data gap, alert on queue lag|Unusable backup|NOT_STARTED|

## M4

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M4-001|CRM-020|P1|-|Gmail authorization|Verify minimal scopes, OAuth state, encrypted token, revocation, expiry and disconnect|Token leakage|NOT_STARTED|
|M4-002|CRM-020|P1|001|Incremental mailbox sync|Deduplicate threads, reconcile cursor and enforce linked-contact and private reply visibility|Private replies|NOT_STARTED|
|M4-003|CRM-021|P1|-|Official WhatsApp setup|Bind approved account and templates, handle unmatched replies and delivery/read events|Wrong account|NOT_STARTED|
|M4-004|CRM-019|P0|001,003|Webhook ingress|Verify raw signature, timestamp, account binding, replay and stale event handling|Spoofed events|NOT_STARTED|
|M4-005|CRM-015|P0|004|Permitted sends|Recheck consent and recipient, bound rates, separate acceptance and delivery, reconcile unknown results without blind retry|Duplicate send|NOT_STARTED|
|M4-006|CRM-022|P1|005|Declarative rules|Validate typed lead-created, stage-changed and task-due triggers, conditions and allowed actions|Unsafe execution|NOT_STARTED|
|M4-007|CRM-022|P1|006|Durable execution|Bound loops, backoff and retries, recheck permissions and suppression, audit dead-letter replay|Runaway jobs|NOT_STARTED|
|M4-008|CRM-023|P1|-|Assignment routing|Verify concurrent round robin by service and availability, manual overrides and no eligible seller|Unfair assignment|NOT_STARTED|
|M4-009|CRM-026|P1|004|Sandbox checkout|Verify selected plan, trial boundaries, signed replay, stale cancellation, failed payment grace and read-only behavior|Wrong charge|NOT_STARTED|
|M4-010|CRM-017|P0|009|Metered account lifecycle|Verify period, taxes, credits, hard caps, authorized overages, alerts, downgrade and provider reconciliation|Unbounded bill|NOT_STARTED|
|M4-011|CRM-018|P0|007,009|Connector and billing audit|Test change metadata, unlink, replay and support access without sensitive values|Missing trail|NOT_STARTED|
|M4-012|CRM-026|P1|010,011|Staging readiness|Drill onboarding, export, backup, recovery, incident response and least privilege, document legal and provider decisions|Missing approval|NOT_STARTED|

## M5

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M5-001|CRM-020|P1|-|Outlook connection|Repeat mailbox permission, cursor, expiry and delivery suite against approved sandbox|Sync drift|NOT_STARTED|
|M5-002|CRM-024|P1|001|Sequence scheduling|Test timezone and business hours, delays, cancellation, reply, opt-out, bounce, complaint, rate cap and final recheck|Unwanted outreach|NOT_STARTED|
|M5-003|CRM-025|P1|-|Public capture|Test validation, abuse limits, provenance, revocation and scoped destination|Spam|NOT_STARTED|
|M5-004|CRM-025|P1|001|Calendar booking|Verify conflicts, timezone changes, retries and visible manual fallback|Double booking|NOT_STARTED|
|M5-005|CRM-027|P1|-|Forecast and team reports|Reconcile weighted pipeline, aging, velocity and cohort conversion by currency, show formula and team scope|Mixed currencies|NOT_STARTED|
|M5-006|CRM-028|P1|-|Delegated provisioning|Revoke access in flight, prohibit implicit content sharing and cross-client aggregation|Partner leakage|NOT_STARTED|
|M5-007|CRM-028|P1|006|Guided migration and launch review|Verify tenant-specific migration, capture through billing E2E, independent security review, load, rollback, incident, export and founder evidence|Unproved operations|NOT_STARTED|

## M6

|Task|Requirement|Priority|Dependency|Deliverable|Acceptance test|Risk|State|
|---|---|---|---|---|---|---|---|
|M6-001|CRM-029|P2|-|Custom objects|Validate typed relations, prohibit arbitrary SQL and code|Execution risk|NOT_STARTED|
|M6-002|CRM-029|P2|001|App extensibility|Test revocation, tenant scope and delivery isolation|Third-party access|NOT_STARTED|
|M6-003|CRM-030|P2|-|Enterprise identity|Verify provisioning, offboarding and session revocation|Stale grants|NOT_STARTED|
|M6-004|CRM-030|P2|003|Enterprise policy|Verify field restrictions, retention and isolation per reviewed threat model|Unsupported claims|NOT_STARTED|
