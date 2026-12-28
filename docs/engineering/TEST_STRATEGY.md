# Gate strategy

Run `make bootstrap` then `make verify-milestone` from the repository root. Use a clean independent clone and a unique COMPOSE_PROJECT_NAME to repeat the setup with no prior volumes. Stop the other local development stack first because host ports are fixed. Never run simultaneous clean builds in the same Maven directory.

|Evidence|Scope|
|---|---|
|RoleTest and HttpBoundaryTest|Role matrix, module cycles, session expiry, per-session throttling|
|WorkspaceIT|One-connection pool, forced policies, local settings, rollback, forged IDs, role mutation matrix, scoped paging, invited identity, revocation, delayed read, audit references and input handling|
|ConcurrencyIT|Two overlapping real transactions race the same workspace key, then retry with a changed payload|
|LeadIT and CustomerIT|Versioned edits and archive, concurrent write conflicts, creation replay, rollback on missing audit context, filtered cursors, lead merge retirement, and tenant and record scope|
|scripts/integration.sh|Dedicated database, application role tests, migrator, independent SQL audit invariants, drop only the generated database|
|scripts/local-check.sh|Role grants, discovery, signed object lifecycle and anonymous denial|
|App.test.tsx and contract.test.tsx|Synthetic component states, role actions, paging and client/OpenAPI response compatibility|
|workspace.spec.ts|Real browser, hosted local issuer, real cookies and API, two sessions, keyboard sign-in, accessibility probes and revocation|
|lead-layout.spec.ts|Long-value lead and duplicate review at 1920, 1440, 1280, 1024, 768 and 390px; no overflow; name/company clamp, email ellipsis, concise accessible action, full UUID copy, keyboard focus, confirmation details, cancel-without-merge and confirmed merge|
|record-lifecycle.spec.ts|Real sign-in and workspace creation, unassigned record filters, versioned edits, links between contacts and accounts, archive confirmation and cancellation, and customer details accessibility|
|scripts/evidence.py|Reject absent, failed or skipped test reports, Java coverage under 80% lines or 75% branches and generated secret values in checked logs or XML|

Use synthetic test mailboxes only. Unit and MVC identity fixtures do not establish OAuth correctness. The browser journey supplies the real local issuer evidence. No provider sandbox, production, AI quality, recovery, capacity or accessibility conformance claim follows from M0. Re-run M0 on all later milestones and extend every check to new endpoints, grants, job paths and failure modes. See [contract §7](../../Athenz_CRM_Codex_Master_Developer_Prompt.md) for the complete negative, load and release matrix.
