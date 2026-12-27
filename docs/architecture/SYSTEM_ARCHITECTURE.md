# System architecture

[ADR 0001](ADR/0001-foundation.md) records implementation choices. The current trust boundaries are shown below.

```mermaid
flowchart LR
  B[Browser] --> V[React with Vite proxy]
  V --> S[Spring Security and HTTP boundary]
  B --> K[Local Keycloak]
  S --> K
  S --> C[WorkspaceController]
  C --> T[WorkspaceService and Role]
  T -->|crm_app transaction| P[(PostgreSQL)]
  F[Flyway] -->|crm_migrator| P
  I[Infrastructure checks] --> O[Private S3 compatible storage]
```

The browser keeps a workspace selection and queries members by workspace and session. It presents actions according to role. The server independently re-evaluates every request. Spring binds a managed identity and a transaction-local actor. Listing returns only active memberships. Management requires an active owner or admin. Admin cannot manage another admin or the owner. No operator or agency access is implicit. Acceptance matches an unexpired invitation and the verified address in a single conditional update. Login and workspace provisioning are restricted to users of the configured issuer. The local realm disables public registration.

A transaction takes a per-actor advisory lock for workspace creation, or a workspace lock for membership changes. It checks authorization after locking. This serializes rare administration changes without a distributed lock. Unique constraints remain authoritative. Store audit field names and receipts before commit. Reads already in flight can return an earlier snapshot. New requests after revocation re-evaluate grants. The frontend refreshes visible sessions every 30 seconds and on focus.

## Planned module ownership

|Milestone|Owner and boundary|
|---|---|
|M1|Sales owns customers and conversion. Pipeline owns deals and transitions. Activity owns tasks. Imports use domain commands and scoped export projections. PostgreSQL search remains permission filtered.|
|M1–2|Transactional outbox writes minimal versioned event IDs with changes. Workers reauthorize actor and tenant, deduplicate by inbox ID, bound retries with jitter, quarantine poison events and expose replay. Handoff owns one fulfillment per won deal.|
|M2|Evidence checks provenance and stores private object references. Proposal owns fixed-precision line versions and immutable rendering. Privacy owns suppression. Reporting reads scoped projections with explicit time and currency.|
|M3|Entitlements reserve atomic usage. AI uses approved minimal sources and structured drafts. Humans approve deterministic application actions.|
|M4–5|Integrations own scoped provider credentials and verified inboxes. Automation uses authorized commands. Payments reconcile authoritative subscription events. Partner access uses explicit revocable tenant grants.|

Modules must expose application commands or read projections to other modules. No direct writes into a neighboring domain. Each new module needs access tests, cycle checks and idempotency tests for external effects. No worker, business outbox, AI call, customer storage path or payment operation exists in M0.

## Deployment boundary

Local Docker services run separately from the host JVM and web process. Spring produces structured HTTP status logs with generated request IDs. Actuator exposes health and database readiness. Metrics export, OpenTelemetry, endpoint alerting, managed keys, production images, backup scheduling, incident drills and hardening remain release work. See [operations](../engineering/OPERATIONS_RUNBOOK.md).
