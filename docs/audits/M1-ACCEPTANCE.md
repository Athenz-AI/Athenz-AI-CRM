# M1 acceptance

Status is in progress. M0 is verified. M1 starts at `ba34be3`.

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
