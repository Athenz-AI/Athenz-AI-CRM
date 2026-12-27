# Lead layout remediation · 27 December 2026

## Scope

Fixed the lead-card and duplicate-review layout while preserving the CRM API, tenant authorization, survivor selection, merge confirmation and audit behavior.

- Replaced the broad fixed `li` grid with a team-member-only rule and lead-card grids using shrinkable `minmax(0, …)` tracks.
- Put duplicate candidates and source details in full-width rows below the lead summary. Candidate rows have their own responsive grid.
- Standardized action button sizing and keyboard focus. Navigation/workspace labels still wrap; action labels stay on one line.
- Kept full lead, company and email values available with controlled wrapping and title text. UUIDs wrap without widening cards. Long survivor names truncate visually while the full accessible name and title remain available.
- Reused status badge styling for lead verification and duplicate state, and existing member status badges.
- Removed no content by clipping. Lead cards have no fixed height.

## Verification

- `npm run lint`: passed.
- `npm test`: 20 tests passed.
- `npm run build`: passed, including strict TypeScript. Vite emitted existing dependency-level `use client` directive warnings.
- Targeted Playwright layout journey: passed at 1920, 1440, 1280, 1024, 768 and 390px. It checked document horizontal overflow, duplicate-panel/card bounds, candidate action bounds, one-line action text, full accessible survivor name/title and keyboard focus-visible outline.
- Full Playwright browser suite: the new layout test passed; the two existing workspace journeys failed against the local workspace API. Workspace creation returned the application’s generic failure backed by `UncheckedIOException`; the no-CSRF workspace request did not complete before the 60 second test timeout. These failures are not counted as passing and the full browser regression gate is not green.
- Backend/security suite was not run for this CSS and frontend-only change.

## Before and after screenshots

These full-page images use the same synthetic layout test. The before set was captured using the committed UI at `122bcc8` on an isolated Vite port. The after set was captured from the working fix on that same port.

| Viewport | Before | After |
|---:|---|---|
|1920|[before](ui-screenshots/lead-layout/lead-layout-before-1920.png)|[after](ui-screenshots/lead-layout/lead-layout-after-1920.png)|
|1440|[before](ui-screenshots/lead-layout/lead-layout-before-1440.png)|[after](ui-screenshots/lead-layout/lead-layout-after-1440.png)|
|1280|[before](ui-screenshots/lead-layout/lead-layout-before-1280.png)|[after](ui-screenshots/lead-layout/lead-layout-after-1280.png)|
|1024|[before](ui-screenshots/lead-layout/lead-layout-before-1024.png)|[after](ui-screenshots/lead-layout/lead-layout-after-1024.png)|
|768|[before](ui-screenshots/lead-layout/lead-layout-before-768.png)|[after](ui-screenshots/lead-layout/lead-layout-after-768.png)|
|390|[before](ui-screenshots/lead-layout/lead-layout-before-390.png)|[after](ui-screenshots/lead-layout/lead-layout-after-390.png)|

M1 remains in progress. M1-004 has not started. Re-run the workspace browser journeys after restoring a healthy disposable workspace API environment; do not mark the full frontend regression green until then.

## Follow-up consistency audit

The follow-up audit covered the implemented sign-in, workspace, team and lead screens. Shared form columns now also use shrinkable tracks, entry layout columns cannot force min-content overflow, compact team rows retain a shrinkable content track, and shared form/modal/row children can shrink within their parent. Existing typography, spacing and Athenz colors remain in place. Lint, all 20 frontend unit tests, production build and the targeted six-width Playwright check passed again after these shared changes.

Unresolved: the existing full browser regression still cannot clear its workspace API journeys in this local environment, so workspace/team modal flows and the full browser regression remain unverified in this follow-up. No backend, database, identity or permission code was changed.

## Lead identity and merge review refinement

- Lead names are clamped to two lines, company names to two lines, and emails ellipsize within their card. Full values remain in the DOM and are exposed with title text.
- Duplicate rows show the concise `Keep this lead` label with an accessible name containing the candidate name.
- Candidate IDs display a short prefix/suffix. `Copy ID` copies the complete UUID and announces success. The confirmation cards provide the same full-ID copy action for both records.
- Replaced the merge fieldset with a blue-tinted confirmation panel. Separate `Record to keep` and `Record to archive` cards show full available identity details; the archive card also shows email, phone and domain.
- Targeted long-value Playwright journey passed at all six viewport sizes. It verified actual mobile email overflow/ellipsis, two-line clamp styles, shortened/copyable IDs, accessible action name, complete identity details, cancellation leaving the source active, and successful confirmation archiving the source.
- `npm run lint`, 20 frontend unit tests and `npm run build` passed. The full browser regression remains pending on the previously documented workspace API failures.

No merge request, authorization rule, endpoint, schema or authentication behavior changed.
