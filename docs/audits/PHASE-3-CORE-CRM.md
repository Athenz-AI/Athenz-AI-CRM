# Phase 3: core CRM · 30 December 2026

**Verdict: PASS for the code. State: CODE READY.** M1-010 to M1-018 are built and tested. M1 is not formally accepted: the repeat audit must come from someone who did not write this code.

## Evidence

|Task|Proof|
|---|---|
|M1-010 timeline|SalesWorkIT: attribution, no updates or deletes, history kept through merge and conversion|
|M1-011 tasks|SalesWorkIT: overdue state in the workspace time zone, completion, reopening, audited reassignment, hidden records stay unnamed|
|M1-012 mapping and dry run|ImportIT: encoding, delimiters, limits, row errors, duplicates, opted-out count, nothing written|
|M1-013 background import|ImportIT: 10,000 rows with a cancellation, a dead worker and a retry gave 9,900 leads and no repeats|
|M1-014 export|ImportIT: every role, visible rows only, formula cells disarmed, each export audited|
|M1-015 search|SalesWorkIT: every kind, literal wildcards, totals and results limited to visible records|
|M1-016 audit view|ImportIT: 16 event types, no values, owners and admins only|
|M1-017 paging|SalesWorkIT: forged, foreign, re-filtered and cross-list cursors refused, stable while rows change|
|M1-018 contact duplicates|SalesWorkIT: contact and lead matches with reasons, hidden records omitted, originals unchanged|

One parameterized test runs every role against owned, shared, team, unassigned, hidden, archived and revoked access for timelines, tasks and search. `sales-journey.spec.ts` completes import, a logged call, qualification, conversion, a stage change, a follow-up task and its completion in a browser, with accessibility checks.

|Check|Where|Result|
|---|---|---|
|Java, web and browser suites|Workstation|49 unit, 163 integration, 62 web, 17 browser, no skips. Lines 91.97%, branches 77.32%|
|`make release`|Hosted, clean checkout|See the pull request|
|Load test with the new screens' queries|Workstation|Passed. Read p95 48 ms and 64 ms. Search p95 298 ms at 100,000 leads|
|Upgrade V17 to V24|Populated copy|Passed|
|Security scan|Workstation|Passed after adding commons-csv 1.14.1|

## Defects found and fixed while building

- Audit event IDs were hashes that are not valid UUIDs, and one event type has no request ID. The browser's response check rejected them.
- Timeline entries on a converted deal were missing because the lookup role could not read deals.
- An eighth sidebar button pushed Sign out off short screens.

## Not verified

- The independent M1 audit
- Imports of real exported files from other CRMs
- Screen readers and manual keyboard review of the new screens

## Remaining risks

1. Search is close to its limit at 100,000 leads in one workspace.
2. Imports run one at a time and take over a minute for 10,000 rows. Each row briefly takes the workspace lock.
3. Uploaded contents stay in the database for up to 30 days.
4. A manager can export everything their team can see.
