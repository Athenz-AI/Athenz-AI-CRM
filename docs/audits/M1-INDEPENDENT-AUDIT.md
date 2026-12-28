# Independent M1 acceptance audit · 28 December 2026

**Verdict — FAIL.** Four scoped tasks have working implementations. Fourteen remain open. The main M1 journey stops after lead intake because qualification and conversion are absent. The 10,000-row import and scoped export gates also lack runnable implementations. Keep M1 open and M2 gated.

## Basis and method

The starting checkout was clean at `9905e8afbbbeeeb20b09da2290771aa69ac667de`, matching GitHub main. [Hosted verification 52215980280](https://github.com/PS-TECH-Solution/Athenz-AI-CRM/actions/runs/52215980280) succeeded for that revision. This audit rechecked the [engineering contract §6 M1 and §7](../../Athenz_CRM_Codex_Master_Developer_Prompt.md), [blueprint §§9, 12 and 15](../product/Athenz_AI_CRM_Market_Research_and_Developer_Blueprint.md), [roadmap](../../ROADMAP.md), [tracker](../../TASKS.md), [handoff](../../STATUS.md) and [prior evidence](M1-ACCEPTANCE.md).

This is a fresh engineering self-review by the coding assistant that contributed to M1. It includes new negative tests against the original code. No independent human sign-off is implied. The review compared the Spring controllers, services, Flyway migrations, [OpenAPI routes](../../packages/api-contract/openapi.json), React views and executable tests. The verification command exercises existing suites. Its evidence script checks test results, coverage and secret exposure without checking whether each required feature exists.

## Requirement assessment

Pass applies to the stated task slice only. Partial and missing rows fail milestone acceptance.

|Task|Requirement|Assessment and evidence|Remaining acceptance work|
|---|---|---|---|
|001|CRM-003 intake|Pass for manual entry. LeadDraftTest, LeadIT and workspace.spec.ts cover provenance, independent verification, permission marker and replay.|CSV remains under 012–013.|
|002|CRM-004 lead matching|Pass for lead candidates. LeadService and CompanyMatchTest cover normalized keys and bounded fuzzy suggestions. LeadIT checks hidden candidates.|Contact matching remains under 018.|
|003|CRM-004 explicit merge|Pass for existing lead relationships. V7–V8 and LeadIT cover canonical ID, competing reverse merges, replay, rollback and retained creation receipts. Browser checks cancel and confirm.|Retest references when timeline and conversion exist.|
|004|CRM-005 lifecycle|Pass after remediation for leads, accounts and contacts. V8–V10, LeadIT, CustomerIT and record-lifecycle.spec.ts cover versioned changes, archive, ownership, filtering and paging.|Deal CRUD and record search are still required.|
|005|CRM-002 access|Partial. Role, WorkspaceService and V5–V9 implement active membership, admin visibility and manager/rep ownership. WorkspaceIT and LeadIT test denial and revocation.|Implement scoped teams, explicit record grants and assignment. Test every role across shared, owned, team, unassigned and revoked states.|
|006|CRM-005 custom fields|Missing. Fixed profile columns only.|Add versioned definitions, typed values, required fields, options and tenant validation.|
|007|CRM-007 pipelines|Missing. No pipeline or stage model, route or editor.|Implement multiple pipelines, ordering, probabilities, rules and synthetic agency defaults.|
|008|CRM-006 conversion|Missing. Account and contact creation are separate requests.|Qualify and convert atomically. Test concurrent retries, stable IDs, history, foreign links and failure rollback.|
|009|CRM-005/007 deals|Missing. No deal aggregate, board, table or stage history.|Implement deal lifecycle and accessible transitions. Enforce version conflicts, close amount, ISO currency, date and loss reason.|
|010|CRM-008 activities|Missing. Audit tables record mutations only.|Add scoped notes, calls, meetings and an attributable timeline.|
|011|CRM-008 tasks|Missing. No follow-up workflow.|Add owner, priority, type, due dates, overdue state, completion and audited reassignment.|
|012|CRM-009 preview|Missing. No CSV mapping or dry run.|Check encoding, limits, mapping, row errors, duplicate handling and counts.|
|013|CRM-003 background intake|Missing. No import worker or durable job state.|Exercise 10,000 rows, provenance, cancellation, retry and deduplication.|
|014|CRM-009 export|Missing. No authorized CSV export.|Enforce row and column scope, neutralize spreadsheet formulas and audit exports.|
|015|CRM-010 lookup|Missing. Membership search and record state filters do not implement sales search.|Test name, email, domain, deal title, filters, suggestions, counts, empty states and recent views by role.|
|016|CRM-018 audit|Partial. Integration SQL checks membership, lead and customer event consistency.|Add scoped audit review and reconcile assignment, conversion, stage and export events with redacted changes.|
|017|CRM-019 API|Partial. OpenAPI, session limits, request IDs, selected tenant, keyset cursors and creation receipts exist. HttpBoundaryTest and integration cases cover current routes.|Complete scope-bound paging and rate-limit evidence on search and remaining sales endpoints.|
|018|CRM-004 contacts|Missing. Contact email and phone normalization exists without candidate review.|Test visible-only contact and cross-record matches and preservation of original values.|

## Findings and remediation

**Critical release blocker — incomplete M1 workflow.** There are no migrations, API handlers or UI journeys for conversion, deals, stage moves, activities or task completion. The 10k CSV, custom field, search and team access requirements also remain unsatisfied. These are missing implementations. Start with 005 and follow the dependency order above. Repeat the full milestone journey and adversarial audit before acceptance.

**High — hidden account ID disclosed through contact, fixed.** A workspace owner could link a rep-owned contact to an account the rep could not read. The account endpoint returned 404, yet CustomerService projected the foreign key directly from the visible contact. RLS on accounts did not filter this column. The same relationship could be silently cleared on profile replacement. The list, detail and mutation projections now resolve the ID through the caller's account visibility. A null selection preserves a hidden link, and an attempted replacement is denied. V10 checks the prior account under caller RLS on unlink and replacement. An authorized owner can still unlink. The UI reports that no account is visible. Future projections must apply the same rule because the raw foreign key remains stored on the contact.

**Medium — fractional version accepted for archive, fixed.** A request with version 1.9 archived a version 1 account with HTTP 200. JSON binding truncated the value before the optimistic check. Disabling Jackson float-to-integer coercion in application.properties enforces the integer precondition. The regression verifies HTTP 400 and an active version 1 record.

**High — incomplete object permission matrix, open.** Workspace membership and sales record visibility use different checks. Writes recheck membership under the workspace lock. Forced row policies scope existing sales records to workspace and role or ownership. Owners and admins can view unassigned records. Manager and rep access is owner-only. Delivery and read-only roles lack sales access. Team and shared grants and their revocation have no end-to-end evidence. Keep these boundaries in place until 005 adds explicit policy and tests.

## Verification ledger

The local checks used synthetic identities, real PostgreSQL with a disposable integration database, and the restricted application role. Logs are ignored under `.local/`.

|Run|Exit|Result|
|---|---:|---|
|`scripts/integration.sh` with new probes before fixes|1|39 unit passed. 44 integration passed, 2 failed, 0 errors or skips. CustomerIT reproduced both defects. See `m1-independent-before.log`.|
|`scripts/integration.sh` after fixes|0|39 unit and 46 integration passed, including all seven CustomerIT cases and post-test SQL invariants. See `m1-independent-retest.log`.|
|`make verify-milestone` after remediation|0|113 passed, zero failures or skips. 39 Java unit, 46 PostgreSQL integration, 24 frontend and 4 Chromium journeys. See `m1-independent-final.log`.|

The final gate passed contract drift, lint, type checks, production build, PostgreSQL role checks, OIDC discovery, private S3 probes, npm audit (zero reported vulnerabilities) and evidence checks. JaCoCo measured 584/600 lines (97.33%) and 267/329 branches (81.16%). Generated XML is under `apps/api/target/{surefire,failsafe}-reports` and `apps/web/reports`.

Chromium exercised real local OIDC sessions, workspace invitation and revocation, lead intake and duplicate review, and customer lifecycle at 390px. The long-value lead journey checked 1920, 1440, 1280, 1024, 768 and 390px, including bounds, text sizing, keyboard focus, UUID copy, merge preview, cancellation and confirmation. Axe checks passed on the tested views. There is no evidence for journeys on the missing screens.

New tests in [CustomerIT](../../apps/api/src/test/java/ai/athenz/crm/tenancy/CustomerIT.java) also race two contact creates with the same key, reject changed replay, force a failed audit insert and verify rollback, reject stale archive after edit, test a direct SQL unlink denial, and verify that visible links remain editable. Existing LeadIT and WorkspaceIT cover separate workspaces, forged paths and cursors, CSRF, revoked access, stale edits, merge replay and rollback. These results cover the exercised paths only.
