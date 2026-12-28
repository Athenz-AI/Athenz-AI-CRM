# ADR 0003 · Sales record access and custom fields

## Context

Lead, account and contact profiles already have a tenant, owner, lifecycle version and creation receipt. Sharing and custom data must follow the same record visibility, including revocation and reassignment. Workspace management uses a separate permission.

## Decision

Represent explicit editors and team members using tenant-local membership IDs. Only active managers inherit access through a team, and only from active record owners in that team. A new membership after revocation has a distinct ID. An explicit editor keeps access across owner changes until the grant is removed. Only owners and administrators can change grants and ownership. A record access mutation consumes the same version as a profile edit.

Use bounded, versioned custom field definitions per workspace and object kind. Keep values in a separate relation keyed by tenant, kind, record and definition. Generated foreign keys enforce tenant-consistent parent links without dynamic table names. PostgreSQL applies the parent's current visibility to value access, including V11 grants. A rule requiring an active parent excludes archived or merged records from value writes. Audit records contain identifiers and operations without profile values.

## Consequences

The existing per-workspace write lock serializes grant and definition updates with profile changes. Keep slow work outside this transaction. The custom value API uses strings for transport and application validation by definition type. Future numeric or date range queries need typed projections and appropriate indexes. Add the deal parent and its visibility tests when the deal aggregate is introduced.
