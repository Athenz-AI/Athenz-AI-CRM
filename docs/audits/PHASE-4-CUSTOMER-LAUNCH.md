# Phase 4: customer launch · 30 December 2026

**Verdict: PASS for the code. State: CODE READY. Customer launch: NO-GO** until staging, legal review and an independent security review are done.

The founder approved seven items and deferred thirteen of the eighteen M2 and M3 tasks. See [ADR 0023](../architecture/ADR/0023-customer-launch.md).

## Evidence

|Item|Proof|
|---|---|
|Workspace export|PrivacyIT: owners only, audited, a file per table|
|Erasure|PrivacyIT: every table scanned for traces, linked records covered, an opt-out still blocks the re-entered address|
|Retention|PrivacyIT: off by default, skips people linked to active records|
|Closure|PrivacyIT: thirty days, cancellable, other workspaces untouched, table list compared with the catalog|
|Replay after a restore|Recovery drill: an erasure, an opt-out and a closure reapplied to an older copy, second replay changes nothing|
|Dashboard|PrivacyIT: visible records only, wins by closing date, currencies kept apart|
|Limits|PrivacyIT: members, records and uploads, clear 409 answer, an import stops cleanly|
|Support, incidents, onboarding|[Support](../support/SUPPORT.md), [incidents](../support/INCIDENTS.md), [getting started](../support/GETTING_STARTED.md). Drafts with open decisions|
|Security review|[Scope and evidence pack](../security/REVIEW_PACK.md)|

|Check|Where|Result|
|---|---|---|
|Java, web and browser suites|Workstation|49 unit, 171 integration, 69 web, 20 browser, no skips. Lines 92.20%, branches 77.65%|
|`make release`|Hosted, clean checkout|See the pull request|
|Upgrade V17 to V25|Populated copy|Passed, row counts unchanged|
|Recovery drill|Workstation, 49 MB|Passed. 25.0 s to recover, 4.9 s of data lost|
|Security scan|Workstation|Passed. 109 packages, no known vulnerabilities, no secrets in history|

`scripts/integration.sh` also reconciles every erasure with its records and every usage count with the real row counts.

## Accessibility

`launch.spec.ts` runs axe with the WCAG 2.0 and 2.1 A and AA rules on nine screens at 1280 and 320 pixels, checks that none scrolls sideways, and completes a task with the keyboard alone, requiring a visible focus ring at each stop it uses. Automated rules find only part of all problems. **Screen reader testing: NOT RUN**, because it needs a person. No claim of WCAG conformance is made.

## Load

PostgreSQL 18.7 on a Ryzen 7 4800H laptop.

|Case|Read p95|Write p95|
|---|---|---|
|100 users, 20 workspaces of 10,000 leads|48 ms|44 ms|
|20 users, one workspace of 100,000 leads|58 ms|66 ms|

The dashboard alone reached a p95 of 437 ms at 100,000 leads, from 11 samples. That workspace is twice the default limit.

## Defects found and fixed while building

- **The first version of the digest check made the lead and contact lists slow.** The load test failed with a read p95 of 407 ms. The opt-out function could not use its index, and its cached plan scanned every opt-out. Both are fixed in V25 before release.
- The privacy ledger used one fixed file name. Off-site copies never overwrite, so later erasures would not have left the host. Each change now gets its own file, and a ledger fault no longer holds up backups. The systemd unit itself has not run.
- An ignore rule for `reports/` hid the dashboard source, so the first hosted run failed. The rule now excepts source folders, and the fix was compiled from a clean clone.
- Lifting an opt-out did not find one that had survived an erasure.
- Opening a form left keyboard focus behind, and completing a task lost it.
- The erase button's accessible name did not contain its visible text.

## Not verified

- Anything on a real host
- Screen readers
- The support and incident processes with real people
- Erasure from third parties. AI, voice and Gmail are off

## Remaining risks

1. Backups keep erased data until they expire, 30 days by default.
2. Erasure does not search free text on unrelated records or deal titles.
3. A compromised owner account can export everything or start a closure.
4. Raising a limit needs a database administrator.
