# Athenz CRM · Frontend audit and remediation

| Dimension | Before / 4 | Revised / 4 | Evidence |
| --- | ---: | ---: | --- |
| Accessibility | 3 | 3 | Named controls and keyboard focus preserved. Chromium and axe checks covered the main journeys. Physical assistive technology remains untested. |
| Performance | 2 | 3 | The authenticated shell no longer loads the two decorative backgrounds or blurs content behind cards. No field timing data. |
| Theming | 2 | 4 | Shared tokens for surfaces, borders, type, status and actions. Color has a consistent UI purpose. |
| Responsive design | 2 | 4 | Collapsible desktop navigation, a stacked mobile layout and filters sized to their contents. |
| Implementation integrity | 2 | 4 | One set of role-aware section controls, stable workspace boundaries and one width preference. |
| **Total** | **11/20** | **18/20** | **Acceptable → Excellent** |

The scores are a design review on a 0–4 scale. They reflect the inspected app and carry no certification.

## Implementation integrity verdict

**Pass after revision.** The previous banner, translucent surfaces, navigation and invitation form all competed for the same attention. The updated hierarchy puts the workspace in the header, destinations in the sidebar and each view’s action beside the task. Search and team access use the existing authorized session. The Impeccable detector returned zero findings on the revised UI files. Visual inspection and interaction tests caught problems outside that detector’s coverage.

## Summary

Nine findings addressed across the original interface and review builds. **P0 0 · P1 2 · P2 6 · P3 1.** The most consequential issues were mobile task placement, the accessible names of workspace controls and the effort of navigating dense record lists.

At 390 px wide, the top of the email input moved from about 706 px to 388 px. The invitation button now fits above the fold on a 390 × 844 viewport. The desktop sidebar expands to 260 px, or 220 px on tablets, and collapses to 74 px. At 740 px and below, four labeled destinations fit across the top for users who have record access. Workspace search is available from the header.

## Findings by severity

Locations refer to the revised code in `apps/web/src`. All fixes below are applied. The standards note identifies the applicable accessibility criterion for the failed label check.

| Priority | Location and category | Problem and resolution | Impeccable action |
| --- | --- | --- | --- |
| P1 | App.tsx 698, styles.css 1279 · Responsive | Stacked identity, banner and navigation pushed invitations below the first screen. Moved identity into the header and removed the banner. | `/impeccable adapt` |
| P1 | App.tsx 321–347, 591–630 · Accessibility | During review, axe flagged visible initials and shortcut hints outside the controls’ accessible names, relevant to WCAG 2.5.3 Label in Name. Separated decoration from names and exposed the shortcut programmatically. Retest passed. | `/impeccable harden` |
| P2 | App.tsx 238–365 · Integrity | Expanded navigation occupied fixed space. Repeated initials in the first compact design were ambiguous. Added a persistent toggle and one workspace control that reveals full names and focuses the current workspace. | `/impeccable layout` |
| P2 | Leads.tsx 542–589, Customers.tsx 170–219, styles.css 798 · Integrity | Record controls consumed several rows. Grouped actions and reserved full width for expanded details and duplicate review. | `/impeccable distill` |
| P2 | styles.css 1410 · Responsive | Equal-width filters truncated the selected ownership text on phones during review. Let both filters size to their contents and wrap when necessary. | `/impeccable adapt` |
| P2 | styles.css 855–871 · Accessibility | Required fields looked optional in record forms. Added visible Required text using the native required state and kept each label intact. | `/impeccable clarify` |
| P2 | styles.css 282–312 · Performance | A foreground illustration and background waves added about 111 KiB and blur layers to daily work. Removed both from the workspace. A single architectural WebP is confined to the entry page. | `/impeccable optimize` |
| P2 | styles.css 1–40, 374–440 · Theming | Color variations between workspace icons lacked meaning. Used neutral initials, a check for the current workspace and blue for active sections. | `/impeccable quieter` |
| P3 | App.tsx 773 onward, Access.tsx sales team section · Theming | Member roles and status lacked clear column labels. Aligned the desktop headings and rows, stacked member details on phones and clarified team access. | `/impeccable polish` |

## Recurring patterns and strengths

The largest usability costs came from repeated decoration and several navigation rows above each task. The revised layout keeps section controls separate from workspace selection. The existing permission rules, explicit merge confirmation, long-value truncation, copy controls and keyboard focus outline remain intact.

## Verification

- Tested sign-in, workspace switching, invitation updates, member details, team management, leads, accounts, contacts and create forms with synthetic local data. Checked the search shortcut, Escape, keyboard activation, simulated taps, focus after expansion, persistence after refresh and draft retention across sidebar changes.
- Inspected settings from 320 to 1920 px and record forms down to 320 px. No horizontal page overflow in those checks. Checked the long-value duplicate review at 390, 768, 1024, 1280, 1440 and 1920 px in the repository suite.
- Axe returned no violations on the sampled sign-in, expanded and collapsed settings, invitation updates, search, team management, record views and create forms. Mobile checks used Chromium emulation. No physical phone, screen reader, Safari or Firefox results are claimed.
- `make verify-milestone` exited 0. All 133 tests passed without skips, including 39 Java unit, 61 integration, 28 frontend and 5 browser cases. Lint, type checks, build and evidence checks passed. In the first run, adding a prefix to the permission value broke a browser assertion for “Do not contact”. The warning now has its own emphasized element. The same test passed without modification.
- Search covers the current authorized workspace page. Desktop width preference is local to the browser. Reloading does not save unsent drafts. The external identity provider retains its own login interface.

## Recommended actions

1. **P1** `/impeccable harden` and `/impeccable adapt` covered control names and narrow layouts. Include a real phone and screen reader in release validation.
2. **P2** `/impeccable layout` and `/impeccable optimize` addressed navigation and repeated artwork. Gather real interaction timing before making performance claims.
3. **P3** Repeat section, workspace and role checks for new CRM screens, then finish with `/impeccable polish`.


## Automatic sidebar follow-up

The desktop rail expands temporarily on pointer entry. A new Playwright regression in workspace.spec.ts checks that the email field stays in place during hover, the rail remains open inside its expanded bounds, leaving closes it, pinning overrides hover, and the draft survives. The compact state returns on reload after unpinning. The final follow-up run of `make verify-milestone` passed 39 unit, 61 integration, 28 frontend and 6 browser tests with no skips. The run log is in `.local/hover-milestone.log`.

## Glass navigation follow-up

Verified the compact, hover and pinned sidebar in the local demo and inspected the 390 px mobile navigation capture. The focused hover test and all 134 cases in the full milestone gate passed. The log is in `.local/glass-milestone.log`. The effect is scoped to the sidebar with an opaque fallback.

The final smoked-glass pass uses the visible workspace as the blur source. Checked the expanded and collapsed states in the demo, the production asset list and the 390 px browser capture. The focused sidebar test and all 134 milestone cases passed in the final run, recorded in `.local/smoke-milestone.log`.

The lighter tint follow-up reduces sidebar opacity to 17–23% and blur to 4 px. Visually checked the overlay against settings headings, fields and rows. The focused hover test and the full milestone gate passed in .local/tint-milestone.log.

## Workspace and record view refresh

The first focused sign-in check flagged low contrast during a text fade. Replaced it with a short translation. The focused browser check passed after the change. The final make verify-milestone run passed 135 cases with no skips, including a regression for search, sort, reset and workspace isolation. See .local/refine-milestone.log.

Separate Chromium checks used synthetic demo records in Settings, Leads, Accounts and Contacts. No horizontal overflow at 320, 390, 741, 768, 900, 1001, 1024, 1092, 1151 or 1440 px. Axe returned no violations at 390 and 1440 px on these four screens. No active animation appeared when opening create forms with reduced motion. The read-only preview uses separate sample fixtures. The milestone tests exercise the real local API.

## Motion verification

Chromium detected animations during member filtering, record sorting, opening a lead form and opening the workspace search dialog. Repeating those interactions under reduced motion returned zero animations in the tested elements. The focused sidebar check passed and make verify-milestone exited 0. See .local/motion-milestone.log.

## Blue glass theme

The six-width lead layout regression passed. Chromium checks of Settings, Accounts, Contacts and Leads found no horizontal overflow across ten widths from 320 to 1440 px. Axe reported no violations at 390 and 1440 px. Filtering, sorting, form and dialog transitions remained active with default settings and inactive with reduced motion. The Impeccable detector returned no findings for workspace.css.

The darker blue variant uses 21–30% panel opacity and 7px blur. The same responsive and axe checks passed, along with make verify-milestone and its six browser tests. See .local/tint2-milestone.log.

At 390 and 1440 px the wave transform changed while the team panel bounds stayed fixed. Reduced motion stopped the drift. The six-width lead check and make verify-milestone passed. See .local/wave-milestone.log.

The new SVG flow check detected a frozen first implementation. With the final frame updates, three points on each contour showed different displacements at 390 and 1440 px. Panel bounds stayed fixed and reduced motion stopped all wave changes. Axe reported no violations across four workspace sections at both sizes. The full make verify-milestone run passed. See .local/flow-milestone.log.

## Shared glass across CRM pages

At 390 and 1440 px the computed tint and blur matched the sidebar on the header, sign-in view, settings panels, workspace search dialog and all three record lists and create forms. Expanded sales teams fit both widths. The Close form hover state retained its light fill after a selector correction. The six-width lead check and make verify-milestone passed. See .local/all-glass-milestone.log.

The rounded header passed the six-width lead regression and make verify-milestone. Chromium checks found no horizontal overflow at ten widths from 320 to 1440 px. Axe reported no violations at 390 and 1440 px on all four workspace pages. See .local/curve-milestone.log.

On Settings, Accounts, Contacts and Leads at 390, 1080 and 1440 px, the glass header remained 5px from the top after scrolling. Workspace search opened from the pinned header. The six-width lead test and make verify-milestone passed. See .local/sticky-milestone.log.

On both navigation surfaces the pointer highlight responded to mouse movement and stayed inactive with reduced motion. The sticky header and search passed at 390, 1080 and 1440 px across all four views. The six-width lead test and make verify-milestone passed. See .local/nav-milestone.log.

## M1-007 integration and sign-in

The local CRM uses the Spring API and Keycloak with PostgreSQL migrations V12 and V13. A stale theme mount initially prevented sign-in after updating the checkout. Recreating the local identity service restored the theme. An outdated account search test fixture was updated to include the field definition request.

The final make verify-milestone run passed 39 Java unit tests, 80 integration tests, 33 frontend tests and 8 Chromium journeys. Session checks returned 401 before login, 200 after the Keycloak callback and 401 after CRM logout. The short-window regression checks the compact sidebar width and sign-out visibility at 1098 by 510 px.

Separate browser checks covered Settings, Accounts, Contacts, Leads and Pipelines on authenticated data. No horizontal overflow appeared at 320, 390 or 1098 px. Axe reported no violations at 390 and 1098 px. Both sign-in steps also passed at 390 and 1280 px. The CRM uses animated SVG waves and the identity provider uses a static wave image.
