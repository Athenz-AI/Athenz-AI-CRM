# Engineering handoff · 30 December 2026

**NON-VOICE AGENTS · Locally verified.** All five generated and saved edited approvals with Qwen on synthetic records. Live Gmail delivery and staging remain unverified. See the [agent audit](docs/audits/LOCAL-AI.md).

**PHASE 4 · CODE READY. Customer launch: NO-GO.** Workspace export, erasure, retention, closure, privacy replay after a restore, dashboard, limits, support documents and the security review pack. Staging, legal review and an independent security review are outstanding. See the [Phase 4 audit](docs/audits/PHASE-4-CUSTOMER-LAUNCH.md) and [ADR 0023](docs/architecture/ADR/0023-customer-launch.md).

**PHASE 3 · CODE READY.** Timeline, tasks, CSV import and export, search, audit view, signed paging and contact duplicates. All 18 M1 tasks are built. M1 still needs an independent audit. See the [Phase 3 audit](docs/audits/PHASE-3-CORE-CRM.md).

**PHASE 2 · CODE READY. Internal release: NO-GO until staging runs on a real host.** Deployment, identity, rotation, monitoring and security scanning passed `make release` in hosted CI and a full rehearsal on a workstation. See the [go/no-go report](docs/audits/PHASE-2-STAGING.md) and the [operations guide](infra/deploy/README.md).

**PHASE 1 · CODE READY.** Opt-outs, durable AI jobs, backup and restore, list speed and safe defaults passed `make release` in hosted CI, plus the restore and load tests locally. Not staging verified. Not authorized for production. See the [Phase 1 audit](docs/audits/PHASE-1-INTERNAL-BLOCKERS.md).

**PHASE 0 · PASS.** The coverage failure is fixed and merged as `3d0cc23`. [Hosted run 52729316930](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52729316930) passed the full release gate. See the [baseline audit](docs/audits/PHASE-0-BASELINE.md) and the [production order](docs/architecture/ADR/0015-production-order.md).

## Founder actions

None of these is complete.

- Repository visibility and access. The repository is currently public and `main` is unprotected.
- Domain, hosting, budget and cloud accounts
- Off-site backup storage, two holders for the decryption key, and a person who receives backup alerts
- Production secrets and MFA enrolment
- A named owner for each alert, a way to reach them, and an outside heartbeat service
- The release signing key, held away from the server
- A mail service for sign-in email
- `workflow` permission for the GitHub login, for signing and full scanning in CI
- Google Cloud consent screen and any required verification
- Privacy policy, terms and legal review
- Independent security review
- An independent repeat of the M1 audit
- Whether representatives may export. They currently cannot
- Retention periods, confirmed by the legal reviewer. Automatic erasure stays off until an owner turns it on
- Every **DECIDE** item in the [support guide](docs/support/SUPPORT.md) and [incident plan](docs/support/INCIDENTS.md)
- A screen reader test by a person
- Final production approval for one named commit and environment

## Earlier checkpoints

**LIVE-VOICE** · Local calls use neural speech and a smaller live model when installed. Busy responses retry automatically. The host can test the agent privately with a desktop or phone microphone. With guest permission, the host can enable spoken English replies for approved calls, interrupt playback and resume human conversation. See [checks](docs/audits/LIVE-VOICE.md).

**OUTREACH · Tested locally.** Published guest page and verified two-browser voice flow. Approval-triggered Gmail submission tested with a simulated provider. Live mailbox consent and configuration remain outstanding. See [checks](docs/audits/OUTREACH.md).

**LOCAL-AI · Tested locally.** Six local AI workflows share job scheduling, personal review history, approved wording and export. Gmail delivery and live calls remain disconnected. See [checks](docs/audits/LOCAL-AI.md).

**STUDIO-AGENTS · Tested locally.** Six rule-based review modes for current-page enquiries and deals. See [checks](docs/audits/STUDIO-AGENTS.md).

**EMAIL-PREVIEW · Tested locally.** Review due follow-up templates for leads on the current page. Gmail delivery remains deferred. See [preview checks](docs/audits/EMAIL-PREVIEW.md).

**STUDIO-01 · Tested locally.** Optional project intake, editable conversion defaults and delivery tracking for won deals. See [Studio checks](docs/audits/STUDIO.md).

## Account menu · 29 December 2026

The avatar opens account details, workspace settings and sign-out. Local make verify-milestone passed 192 cases. See [checks](docs/audits/ATHENZ-IDENTITY.md).

## Google verification recovery

The local Google broker now refreshes email verification on sign-in. Existing denied sessions require a new Google sign-in. See [checks](docs/audits/GOOGLE-LOGIN.md).

## Google sign-in · 29 December 2026

Optional Google login through Keycloak passed the [local redirect check](docs/audits/GOOGLE-LOGIN.md). Google returned its sign-in screen for the configured local client. Interactive consent and token exchange remain untested. Other environments default to disabled until [provider configuration](infra/identity/README.md).

## ATHENZ redesign · 29 December 2026

The light interface and Keycloak theme passed the local release gate with 189 cases. See [identity review](docs/audits/ATHENZ-IDENTITY.md). The earlier Cloudflare package predates this UI. M1 remains open.

## Cloudflare staging candidate

After integrating M1-009, local `make release` passed 188 cases and the production smoke test through V15. M1 remains open. No live deployment or customer release. See the [audit](docs/audits/CLOUDFLARE.md) and [runbook](infra/cloudflare/README.md).

## M1-008 · Qualification and transactional conversion

V14 adds versioned qualification and atomic conversion to an authorized account, contact and one deal. The conversion receipt preserves the original lead and filters linked IDs according to current access. Canonical merge protection, replay, rollback, audit reconciliation and responsive browser regressions passed.

The full local gate passed 170 tests with zero failures or skips. Earlier browser failures are recorded in the acceptance evidence. Eight of 18 M1 tasks are verified. Next is M1-009 deal lifecycle and atomic stage moves, followed by activities and follow-up tasks. M0 remains the last accepted milestone.

## Synchronization checkpoint

Local conversion commit `987e76e` and remote UI and Keycloak commit `c307f9a` are the two parents of this integration. The lead card retains the remote record tools layout and shows conversion actions and receipt details. Converted sources stay excluded from merge actions.

The merged gate passed 173 tests with zero failures or skips in a fresh synthetic stack using alternate loopback ports. The existing development data and Keycloak realm stayed in place. The remote commit's hosted run timed out in the custom fields browser journey. All nine browser journeys passed locally on the merged revision. Existing local Keycloak realms imported before the port change need the 5174 callback described in [the infrastructure guide](infra/README.md).

GitHub Actions passed on merge commit `445a6a4`. [Hosted verification](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52307217241).

## M1-009 · Deal lifecycle and stage history

V15 and the deal API support creation, edits, archival, stage moves, owner assignment, sharing and typed custom fields. Table and Kanban views expose record detail and stage history. Stage moves commit together with required closing fields and the audit trail.

The full isolated gate passed 184 tests with zero failures or skips. Selecting a section now dismisses the temporary sidebar overlay so it cannot intercept the next content action. The merge checkpoint `445a6a4` passed [hosted verification](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52307217241). Nine of 18 M1 tasks are verified. M1-010 activities and timeline is next. M0 remains the last accepted milestone.

## CRM frontend review

The glass workspace and Keycloak login theme were integrated with the M1-007 backend. The local application uses http://localhost:5174 and proxies the Spring API on port 8081. The full verification run passed 160 cases, including eight browser tests. See the [navigation decision](docs/architecture/ADR/0004-workspace-navigation.md) and [UI checks](docs/audits/CRM-UI.md).

## M1-007 · Configurable sales pipelines

V13 seeds the Agency pipeline and stores immutable stage revisions. Owners and admins can create multiple pipelines and edit names, order and probabilities. Stage IDs and outcomes survive edits. PostgreSQL applies workspace and role policies and records an audit event with every revision.

Commit `a7ddd03` is on GitHub main and passed hosted verification. The full gate passed 157 cases with zero failures or skips. Seven of 18 M1 tasks are verified. [Hosted verification](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52265125554). M0 remains the last accepted milestone.

## M1-006 · Typed custom fields

V12 adds tenant-scoped definitions and profile values for leads, accounts and contacts. Owners and admins manage text, number, date, boolean and choice definitions. Sales users can edit values through authorized profile writes. Reads follow parent record visibility, and changes are audited in the same transaction.

Commit `72e85f5` is on GitHub main. The full local gate passed 143 tests with zero failures or skips. Hosted verification passed. [Hosted verification](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52264415278). Six of 18 tasks are verified. M0 remains the last accepted milestone.

## M1-005 · Sales team and record access

Started from `2578894`. V11, AccessService, Access.tsx and the OpenAPI routes add team management, explicit sharing, and assignment for leads, accounts and contacts. The local gate passed 132 cases with zero failures or skips. See [M1 evidence](docs/audits/M1-ACCEPTANCE.md). The independent audit below describes the earlier four-task baseline.

Remaining batches follow [TASKS.md](TASKS.md). Configure pipelines and implement conversion and deals (007–009), activity and tasks (010–011), CSV preview, import and export (012–014), scoped search, audit and paging (015–017), and contact matching (018). Extend object access to deals when introduced. Repeat the independent acceptance audit after all 18 tasks. M0 remains the last accepted milestone.

## Independent M1 audit

**FAIL for formal M1 acceptance.** The [audit report](docs/audits/M1-INDEPENDENT-AUDIT.md) maps all 18 tasks to original requirements. GitHub main matched `9905e8afbbbeeeb20b09da2290771aa69ac667de` at audit start and [hosted CI passed](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52215980280). M0 remains the last accepted milestone.

New adversarial tests reproduced a hidden account UUID disclosure through a visible contact and acceptance of fractional versions. CustomerService filters account IDs and preserves hidden relationships. V10 enforces prior account visibility when changing links. JSON binding rejects fractional versions. Both fixes passed the disposable database retest.

Final local `make verify-milestone` exited 0 with 113 passes (39 Java unit, 46 PostgreSQL integration, 24 web and 4 Chromium), zero failures or skips. See `.local/m1-independent-final.log` and the audit ledger for coverage, six-width browser results and missing journeys.

Resume at M1-005 with team membership, explicit shares, assignment and a role-by-record permission matrix. Rerun the end-to-end conversion, stage, task, CSV and security gates when the remaining features exist. Keep M2 gated.

## M1 resumption · 28 December 2026

Baseline local and remote `main` matched at `1cb282d34c10024fd467585216143354fe3e749f`. The fresh local `make verify-milestone` exited 0 with 39 Java unit, 36 disposable PostgreSQL integration, 20 frontend and 3 browser cases. All six responsive widths, workspace membership, merge cancel and merge confirm passed. The earlier stale development API failure did not recur. PostgreSQL roles, private storage, OIDC, lint, typecheck, production build and npm audit passed. The ignored log is `.local/m1-resume-baseline.log`.

M1-004 record lifecycle is verified for lead, account and contact profiles. `make verify-milestone` exited 0 with 39 Java unit, 43 PostgreSQL integration, 24 frontend and 4 Playwright cases. The new lifecycle browser journey covers create, edit, filters, contact account links and archive confirmation and cancellation. The responsive and merge regressions passed. See [M1 evidence](docs/audits/M1-ACCEPTANCE.md) and `.local/m1-004-verify.log`.

Next is M1-005 team and object access. Define tenant-scoped team membership and explicit record shares, add audited assignment, and verify role, scope and revocation across the three record types before lead conversion. Deals still depend on pipelines and conversion. M1 remains in progress.

## Historical UI checkpoint · 27 December 2026

The UI remediation used backend revision `122bcc8` (M1-003). All 98 cases passed locally. See [the UI audit](docs/audits/UI-LEAD-LAYOUT-REMEDIATION.md). GitHub Actions succeeded for `dc2876f5ec1b434e4290fb67c73f3da8b2bee98d` ([run 52152373039](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52152373039)) and `6c2695a65805b968c3ada7761e25a2aa6414f091` ([run 52152572092](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52152572092)).

- Read both supplied specifications. Initialized a dedicated local Git repository separate from the unrelated parent checkout. That checkpoint preceded the GitHub setup below.
- M0-001 through M0-012 cover CRM-001, CRM-002, CRM-018 and CRM-019 foundations. Refer to [tasks](TASKS.md), [traceability](docs/product/REQUIREMENTS.md), [architecture](docs/architecture/SYSTEM_ARCHITECTURE.md) and [M0 evidence](docs/audits/M0-ACCEPTANCE.md).
- `make bootstrap` passed on an isolated clean clone of ff8430f. `scripts/integration.sh` at f53e9b3 passed 9 unit and 19 integration tests. At 5f797a1, make migrate seed-demo and make verify-milestone exited 0. All 44 local suite cases passed with no skips. Java line coverage 96.35%, branch 86.42%. The audit and docs/audits/M0-local.json record evidence.
- M0-011 completed. Use a clean checkout on a trusted development host with `make bootstrap && make verify-milestone`. Record the exact revision and exit codes. The workflow is configured for pull requests, manual dispatch and pushes to `main`. See the hosted runs below. Do not publish or deploy from this workspace without authorization.
- Provider credentials are unnecessary for M0. All live integrations, pricing, billing, pilot activity and staging/production deployment await separate decisions. See [approval register](docs/engineering/PROVIDER_APPROVALS.md).
- Restored the original development Compose stack after stopping the temporary verification services. Local checks, migration and repeat seed exited 0. Started `make dev` and verified http://localhost:5173, readiness UP and anonymous session HTTP 401. Stop development before running the gate again. Ignored evidence resides under .local/clean and .local/final.log. The Docker host had about 1 GiB free during verification. Check capacity before further image downloads.

## Workspace storage and GitHub

The active checkout stays at `/mnt/D/Athenz AI CRM`. Local Maven, npm, Chromium and temporary data use `.local/tooling`. PostgreSQL, Keycloak and SeaweedFS use `.local/postgres`, `.local/keycloak-h2` and `.local/objects`. Project-specific Chromium and npm cache files were moved. Shared Maven and browser components were copied for local reuse. The host Docker daemon still keeps images and metadata on its configured data root. The original named database volume remains as a rollback source.

At `4f892a3`, local `make verify-milestone` passed 44 tests with zero skips on the relocated database. The copy preserved 10 workspaces, 18 memberships and 28 audit rows at migration time. PostgreSQL on this NTFS3 mount warned that some files from the dropped disposable database remained in its old directory. The application database, runtime access and browser journey passed. See `.local/storage-verify.log`.

The repository was recorded here as private. On 30 December 2026 it was publicly readable. Fetch uses the supplied HTTPS URL and push uses the workstation's authorized GitHub SSH credentials. The HTTPS OAuth token lacks the workflow scope. New commits use PRABHUSIDDARTH's GitHub no-reply email and the Codex co-author trailer. Existing commit IDs are preserved for evidence.

[Hosted M0 run](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52140292065) was dispatched for `4f892a34b6ab2bbfad2606ff713c9ff8cd250a35`.

The first hosted run completed bootstrap but failed at integration startup because its Compose version lacks `start --wait`. The [retest](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52140704787) at `1077a6e` passed. The downloaded reports under `.local/hosted-m0` confirm 44 passes and zero failures or skips. The revised start and health check succeeded locally.

## M1 manual intake

M1 starts at `ba34be3`. The full baseline suite passed 44 cases. The PostgreSQL disposable-database investigation found no catalog entry and 35 left-behind files. Active database files were untouched. Follow the [M1 acceptance record](docs/audits/M1-ACCEPTANCE.md) for the test failures and remediation.

The implemented slice adds the lead form, visible-only listing and detail, tenant-scoped persistence, provenance and permission markers, normalized duplicate signals, request replay protection and append-only audit metadata. Results for the final combined M0/M1 run are recorded in the acceptance report. Manual intake covers part of CRM-003. CSV and the rest of M1 remain subject to their own gates.

M1-001 passed the combined suite with 77 tests and no skips. Next in dependency order is M1-002 duplicate candidate review. The exact lead warning already respects row visibility. Add explainable fuzzy company candidates before beginning explicit merge.

M1-002 lead candidate review passed the combined M0 and M1 suite with 89 tests and no skips. It adds bounded exact and one-edit company matches with visible reasons. Contact candidate review is tracked in M1-018. Resume with M1-003 explicit survivor selection. Preserve both source history and the survivor ID, add tenant-consistent references, and verify that retrying or losing record visibility cannot bypass audit or introduce another lead.

## M1-003 checkpoint

Explicit lead survivor selection passed `make verify-milestone` with 97 cases and no skips. V7 preserves source data and creation receipts, records the canonical link and merge audit atomically, and removes the retired source from active lists. Merge requires owner/admin permission, two same-workspace leads, explicit confirmation and an idempotency key. See the M1 acceptance report for test coverage and the documented first-run correction.

The next task is M1-004 record lifecycle. Start by defining version preconditions for lead edits and archive, the ordinary lifecycle for accounts and contacts, and how active filters distinguish ordinary archival from V7 merge retirement. Retain original lead receipts and resolve conversion and timeline references through the canonical link. Add authorization, conflicting edit, archive and replay tests before rerunning `make verify-milestone`. M1-004 was not started during this usage checkpoint.

## Lead UI layout checkpoint

Lead intake cards and duplicate review now use component-specific grids with shrinkable `minmax(0, …)` columns, a full-width candidate section below the lead summary, controlled wrapping for long values, truncated survivor action labels with full accessible names, reusable status badges and shared button focus sizing. The global fixed `li` grid was narrowed to team-member rows; responsive navigation labels retain wrapping. No API, authorization, merge confirmation or backend behavior changed.

Frontend lint, 20 unit tests and production build passed. The new browser layout journey passed at 1920, 1440, 1280, 1024, 768 and 390 pixels, including panel bounds, no horizontal page overflow, action label accessibility and keyboard focus. The existing full browser suite had one passing layout test and two failures caused by local workspace API behavior. Before and after captures for every viewport are linked from the [UI remediation report](docs/audits/UI-LEAD-LAYOUT-REMEDIATION.md). No M1-004 work was started.

## Cross-screen consistency checkpoint

The follow-up is limited to shared frontend sizing: sign-in and form grids now use shrinkable tracks, team rows use a shrinkable content column, and shared modal/form/row content may shrink inside its parent. After these changes, lint, 20 frontend unit tests, production build and the targeted six-width browser check passed. The full browser suite remains pending; workspace API failures still block its two existing workspace journeys. See the follow-up audit in the UI remediation report. No backend/security work or M1-004 work was started.

## Lead identity refinement checkpoint

Lead cards now clamp long names and companies to two lines and ellipsize long email values while keeping full text available. Candidate actions display `Keep this lead` with a descriptive accessible name that includes its visible label. Displayed UUIDs are shortened and can be copied in full. Merge confirmation separates complete available keep/archive identity details into labeled cards.

The first clean full-gate attempt caught two Axe label-content violations (accessible names omitted visible `Copy ID` / `Keep this lead` text). The labels and browser selectors were corrected without weakening Axe assertions. The subsequent `make verify-milestone` exited 0: 39 Java unit, 36 PostgreSQL integration, 20 frontend unit and 3 Playwright tests passed with zero failures/skips; npm audit found zero high severity vulnerabilities; JaCoCo reports 362/371 lines (97.57%) and 169/197 branches (85.79%). The targeted test covers six widths, full-ID clipboard reads, confirmation identity details, cancellation leaving the source active, and successful merge. The earlier workspace API failures were from a stale dev process; the existing workspace journeys pass when the gate starts a clean API process. No backend behavior/schema/auth changes or M1-004 work occurred. Commit `dc2876f5ec1b434e4290fb67c73f3da8b2bee98d` was pushed to `main`. The final hosted regression subsequently passed at `1cb282d` ([run 52153165557](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52153165557)).
