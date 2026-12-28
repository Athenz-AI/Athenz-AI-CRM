# M1 acceptance

Status is in progress. M0 is verified. M1 starts at `ba34be3`.

The [independent M1 audit](M1-INDEPENDENT-AUDIT.md) found that the milestone fails formal acceptance. The results below describe individual implementation checkpoints. M1-010 through M1-018 remain open.

## M1-009 deals and atomic stage moves

DealIT covers version and closing validation, concurrent moves, rollback, replay, list scope, role changes and hidden customer links. Chromium exercises table and keyboard Kanban journeys, closure, reopening, archival and a 390px layout. V15 also upgraded a disposable V14 database and backfilled two existing conversion deals.

The first independent audit query failed because its subquery returned multiple columns. The corrected query joins the latest stage history row and compares it with the deal. The first full gate reproduced an upstream browser timeout when the expanded sidebar intercepted Manage custom fields after navigation. Selecting a section now closes hover preview. The browser test verifies the rail width and retains the required-choice assertions.

Final `make verify-milestone` exited 0 with 39 Java unit, 99 PostgreSQL integration, 36 frontend and 10 Chromium passes. There were zero failures, skips or npm audit findings. Coverage was 1184/1214 lines and 645/818 branches. Log is `.local/m1-sync/.local/m1-009-release.log`.

## M1-008 qualification and conversion

ConversionIT checks role and tenant boundaries, version conflicts, concurrent replay, linked UUID filtering, canonical lead protection and rollback after account creation. The database gate reconciles qualification events, deals and receipts. Chromium verifies qualification, conversion and the linked account, contact and stored custom value.

The first gate found a receipt refresh race. The fix preserved the results when the query moved to the new lead version. The second gate passed conversion but timed out waiting for the workspace list before the six-width layout test. A bounded 15-second login wait resolved that startup failure. The third `make verify-milestone` exited 0 with 39 Java unit, 91 PostgreSQL integration, 32 frontend and 8 Chromium passes. There were zero failures, skips or npm audit findings. Coverage was 1032/1060 lines and 557/708 branches. Log is `.local/m1-008-release.log`.

### Integration with the workspace UI update

The merged revision combines `987e76e` and `c307f9a`. An isolated PostgreSQL, Keycloak and object-store stack used ports 15434, 18180 and 18333 for verification. Repository port defaults were restored. Bootstrap passed after the initial database checkpoint outlasted the health check. The first merged gate found that the hover sidebar intercepted the Contact details click. The conversion journey now activates record details with the keyboard and checks the same linked values.

The final merged gate passed 39 Java unit, 91 PostgreSQL integration, 34 frontend and 9 Chromium tests, with zero failures, skips or npm audit findings. Six-width layout, merge confirmation and conversion passed. Coverage was 1032/1060 lines and 557/708 branches. Log is `.local/m1-sync/.local/m1-merge-release.log` from the original checkout.

## M1-007 configurable pipelines

V13 seeds the Agency template for existing and new workspaces. PipelineIT verifies stage validation, supported roles, revocation, isolation, replay and stale or competing edits. The Chromium journey verifies multiple pipelines, invalid names, reordering and edits at 390px.

Local `make verify-milestone` exited 0 with 39 Java unit, 80 PostgreSQL integration, 31 frontend and 7 Chromium passes, zero failures or skips. Coverage was 945/971 lines and 500/624 branches. Log is `.local/m1-007-gate.log`.

## M1-006 typed custom fields

V12 enforces tenant-matched parent links and applies parent visibility to custom values. FieldIT checks required values, supported types, allowed choices, stale definitions, replay, hidden parent records, archival and rollback. The browser journey checks required choice validation and preservation during account edits.

The first full run failed a browser selector for the required combobox. After selecting by its accessible role and name, the focused browser run and full milestone gate passed. The final run recorded 39 Java unit, 69 PostgreSQL integration, 29 frontend and 6 Chromium passes, zero failures or skips, and no npm audit findings. Coverage was 838/861 lines and 420/533 branches. Log is `.local/m1-006-final.log`.

## M1-005 team and record access

V11 and AccessService extend record visibility to active managers of an owner's team and explicit shared editors. Owners and admins manage team membership, sharing and reassignment. Active membership IDs, tenant-matched references and workspace locks protect mutations. Revoking and re-inviting a member creates a new identity for grants. The existing V10 link protection and integer version checks remain in the gate.

The first integration run failed one test. RLS rejected a rep's reassignment before the owner-change trigger could run. The revised test checks both the RLS denial and an independent trigger denial while the rep retains visibility via a share. The sandboxed Vitest workers timed out during startup. The host rerun passed all 27 tests.

Local `make verify-milestone` exited 0 with 39 Java unit, 61 PostgreSQL integration, 27 frontend and 5 Chromium cases, zero failures or skips. Coverage was 702/722 lines and 321/401 branches. AccessIT covers six roles, three record kinds, ownership races, team removal, revocation, invalid grants, replay, CSRF and SQL denials. LeadIT checks creation receipt visibility after transfer. SQL reconciles grants against audit events. Browser tests exercise two sessions, team creation and editing, sharing, revocation, transfer, and the earlier six-width merge checks. The frontend test also submits an access form after stale cache replacement. Local log is `.local/m1-005-gate.log`.

## Disposable PostgreSQL database investigation

The relocated PostgreSQL 18 data directory is on the workstation's NTFS3 mount. The earlier integration log records `DROP DATABASE` warning that `base/17325` could not be removed because it was nonempty. A read-only query of `pg_database` found no row for OID 17325. A directory check inside the existing database container counted 35 files in that old directory. The warning concerns residual files from the dropped disposable database. The evidence does not identify the underlying unlink or directory iteration failure. No database files were changed or removed by the investigation. Keep active database management separate from this filesystem issue.

## Baseline and first implementation run

At `ba34be3`, the full `make verify-milestone` run passed all 44 M0 tests. Java coverage was 185/192 lines and 70/81 branches. The working tree contained a pre-existing untracked editor lock, which was left in place and excluded from commits.

The first combined run passed 28 Java unit tests and all 19 existing M0 integration tests. Six new LeadIT assertions failed because its response helper removed punctuation from JSON and retained the letter d from the id property name. It produced malformed fixture UUIDs. The test helper now reads the id field with JsonPath and parses the actual UUID. Expected API behavior and assertions were preserved.

A separate scratch-directory probe on the same NTFS3 mount ran four rounds of 600 file creations and unlink operations while enumerating the directory. All 2,400 scratch files were visited and unlinked, with zero leftovers. The earlier database warning did not reproduce in the baseline regression, so the cleanup failure remains intermittent or dependent on the database's filesystem access pattern. No active database files were used in this probe.

The first browser regression identified two accessibility markup issues. Settings and Leads are same-page controls, so their wrapper now uses a plain container instead of a second navigation landmark. The lead form's select labels now point to their controls explicitly. The existing M0 browser test was preserved verbatim.

A separate reviewer inspected the intake authorization, duplicate visibility and audit transaction without modifying files. The reviewer found no blocking defects and identified a receipt visibility requirement for future transfer and archival. This follow-up is recorded in the data model.

## Manual intake verification

`make verify-milestone` exited 0 after the browser fixes. All 77 cases passed with zero failures and skips. The suite ran 29 Java unit cases, 28 PostgreSQL integration cases, 18 web component or contract cases and 2 browser journeys. Java coverage reached 301/310 lines and 129/149 branches. The leads package reached 104/106 lines and 53/62 branches. The API contract, frontend build, redaction checks and signed storage probes passed. PostgreSQL created and removed the disposable integration database. Local logs and XML remain under ignored output paths.

The browser exercised create, duplicate display and cross-workspace denial using real Keycloak sessions. Integration cases covered tenant and cursor forgery, CSRF, expired access via revocation, eligible and ineligible roles, replay and conflicting payloads, paging, owner scope and transaction rollback on missing audit context. The SQL verifier independently checked the lead/audit relation.

M1-001 is verified. Exact normalized matching of leads is implemented. CRM-003 CSV and the rest of the M1 milestone remain open.

## Lead candidate review

M1-002 now has a lead-specific review surface. The reviewer can see exact normalized reasons or a conservatively bounded one-edit company-name suggestion. The candidate search and source lead lookup both use the existing tenant and record visibility rules. Candidates leave source and potential survivor records unchanged. Contact candidate coverage remains tracked in M1-018, which depends on the contact lifecycle. Explicit survivor selection remains M1-003.

The first candidate run passed backend integration, including visible-only exact and fuzzy cases, and the original M0 browser journey. The lead browser assertion found both the visible lead name and the same name embedded in visually hidden button text. The duplicate-review control now uses an accessible button label with the record name and keeps the lead name assertion on the rendered list. Existing regression assertions were preserved.

The [hosted manual-intake verification](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52143949447) passed at `3183a11009037b213e53f68e8e9e2d606633dda8`. Downloaded XML under `.local/hosted-m1-intake` independently confirmed 77 cases with zero failures, errors or skips.

The final candidate run passed `make verify-milestone` with 89 tests and zero skipped or failed. The suite contained 39 Java unit, 29 PostgreSQL integration, 19 web component or contract cases and 2 browser journeys. JaCoCo measured 340/349 lines and 156/183 branches overall. In the leads package it measured 143/145 lines and 80/96 branches. Both browser journeys and their accessibility checks passed. The local log is `.local/m1-candidates-final.log`.

M1-001 and the lead-specific M1-002 are verified. Contact duplicate review retains its own acceptance in M1-018. M1-003 explicit survivor selection, CSV and the remaining milestone tasks are open. M1 as a whole remains in progress.

## Explicit survivor selection

M1-003 starts at `996fc7b`. Flyway V7 records source and survivor IDs, actor and request metadata. Merge requires an owner or admin, same-workspace leads, an explicit confirmation and a request key. The operation retires the source from active lists and candidate review while preserving its ID, fields, creation receipt and original audit event. It leaves the survivor's ID and fields unchanged. Existing canonical targets cannot become sources. The restricted trigger writes the retirement and audit event in the merge transaction.

The first gate stopped at TypeScript compilation because the new read-only merged flag was included in the derived lead intake form type. The form type now omits that flag. The rerun tests role denials, revocation and replay, CSRF, both directions of cross-workspace ID forgery, competing reverse merges, self-merge, confirmation, and rollback following a database uniqueness rejection. SQL post-verification checks that every source retirement, canonical link and audit event agrees.

`make verify-milestone` exited 0 after the fix. All 97 tests passed with zero skips, including 39 Java unit cases, 36 PostgreSQL integration cases, 20 web component or contract cases and both browser journeys. The browser selected a survivor, canceled once, confirmed the merge and checked that the survivor stayed active while the source disappeared from the active list. The original M0 browser assertions remained intact. The post-test SQL invariants passed. JaCoCo reported 362/371 lines and 169/197 branches overall. See `.local/m1-003-final.log` and the ignored generated XML reports.

M1-003 lead survivor selection is verified locally. Contact-specific merge work and the remaining sales record lifecycle are outside this slice. M1 remains in progress.

## Resumption baseline

Local and remote main matched at `1cb282d34c10024fd467585216143354fe3e749f`. A fresh `make verify-milestone` exited 0 with 39 Java unit, 36 PostgreSQL integration, 20 frontend and 3 Playwright cases. The browser suite exercised the six responsive widths, login and membership, duplicate review and merge cancellation and confirmation against a fresh API process. The stale API regression did not recur. Lint, typecheck, production build, contract checks, role and storage probes and npm audit passed. JaCoCo measured 362/371 lines and 169/197 branches. Log: `.local/m1-resume-baseline.log`.

## M1-004 record lifecycle

V8 adds ordinary lead archival and versioned profile changes. V9 adds account and contact lifecycle and tenant-scoped contact links. All three record types support list, detail, create, edit, archive, state and ownership filters, and bounded paging. Team sharing and deal lifecycle have separate dependencies.

A separate reviewer inspected the SQL and service boundaries. The implementation now rejects incomplete lead profiles, reapplies filters to the cursor lookup, audits normalized key changes and rejects combined archive/profile changes at the database boundary. The disposable database tests verify stale and concurrent writes, creation replay, rollback on missing audit context, hidden and foreign IDs, archived-link handling, and archive versus merge retirement. Read-only SQL checks reconciled both lifecycle audit ledgers.

Final local `make verify-milestone` exited 0 with 39 Java unit, 43 PostgreSQL integration, 24 frontend and 4 Playwright cases, with zero failures or skips. Java coverage reached 576/592 lines (97.30%) and 257/321 branches (80.06%). Lint, typecheck, production build, contract check, private object probes, npm audit and evidence generation passed. The lifecycle journey used real sign-in and verified linked customer records, edits and archive cancellation and confirmation. The existing layout, merge and workspace journeys passed. Log: `.local/m1-004-verify.log`. M1-004 passed. Formal M1 acceptance remains pending.
