# Workspace data model

The authoritative DDL lives in [Flyway](../../apps/api/src/main/resources/db/migration). V1 creates relations and transaction settings. V2 limits member visibility and transitions. V3 requires active membership for metadata. V4 reserves administrator grants and removal to the owner. Run migrations in order before starting request traffic.

```mermaid
erDiagram
    IDENTITIES ||--o{ WORKSPACES : creates
    IDENTITIES o|--o{ MEMBERS : activates
    WORKSPACES ||--|{ MEMBERS : contains
    MEMBERS ||--o{ AUDIT_LOG : records
    MEMBERS ||--o{ RECEIPTS : targets
    IDENTITIES ||--o{ AUDIT_LOG : acts
    IDENTITIES ||--o{ RECEIPTS : requests
```

|Relation|Keys, ownership and lifecycle|API|
|---|---|---|
|identities|Global UUID with unique OIDC issuer and subject. RLS only exposes the matching principal. No global role or stored token.|GET session provisions on first use|
|workspaces|tenant_id UUID, name, creator, creation_key, created_at, version. Creator and key uniquely identify provisioning retries before a workspace exists. Only active membership permits discovery.|POST workspaces and GET session|
|members|Composite tenant_id and member UUID, actor nullable before acceptance, normalized email, role, status, expires_at, created_at, version. Unique live address per tenant and active membership per actor/tenant. Index by tenant and email. Only actor, status and version may be updated.|Team listing, invite, accept, revoke|
|audit_log|Composite tenant and event UUID, actor, operation, composite member reference, changed field names, request ID, created_at. Tenant/time index. Runtime insert only. Owner membership represents workspace creation.|Atomic with each mutation, reader deferred|
|receipts|Tenant, actor, operation and request key. SHA-256 over normalized input for equality checks, composite result reference and created_at. Hashes can be linkable and require protection.|Invite and acceptance replay|

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: creator only
    [*] --> INVITED: authorized team invite
    INVITED --> ACTIVE: matching verified address before expiry
    INVITED --> REVOKED: withdraw
    ACTIVE --> REVOKED: remove non-owner
    REVOKED --> [*]
```

Expiry blocks acceptance after 48 hours. The row remains invited in storage and the API reports EXPIRED until withdrawal. Revoke before re-inviting an expired address. Re-invitations get distinct IDs. Audit records and stale references never transfer to a new invite. All time columns are timestamptz instants. Runtime session timestamps must be rendered with an explicit timezone when exposed.

All local examples are synthetic. No automatic purge runs. Decide retention for addresses, receipts, audit metadata and backup copies with privacy review before customer use. Sales, communication, privacy, billing and AI tables follow [blueprint §12](../product/Athenz_AI_CRM_Market_Research_and_Developer_Blueprint.md) at their own gates.

## Manual lead intake

Flyway V5 adds leads and a separate lead audit relation. Leads carry tenant ID, creator identity, tenant-matched owner membership, idempotency key and fingerprint, display values and normalized match keys. Source, channel, provenance, permission basis and verification are independent. The intake role can insert new leads and read scoped rows. There are no edit or delete grants in V5.

The database evaluates the current active workspace role and checks ownership through the tenant-local membership. The application takes the existing workspace transaction lock for creation to serialize retries with revocation. A fixed, privileged trigger inserts a metadata-only audit event in the same transaction. The runtime cannot directly add, alter or delete audit rows. List cursors and duplicate candidates are both subject to the same lead visibility policy.

Before implementing ownership transfer or archive, define how to resolve creation receipts when the original caller loses record visibility. The V5 unique constraint still prevents replay from creating a second lead. A future receipt lookup must preserve that guarantee and must not reveal details of an inaccessible lead.

V6 adds an index over tenant, three-character company prefix, creation time and lead ID for bounded fuzzy candidate review. Reads use V5 lead visibility and the candidate endpoint returns the reason without disclosing invisible records.

V7 records explicit lead merges in an append-only relation with tenant-consistent source and survivor references, a workspace and actor scoped request key, and the original audit correlation. A restricted trigger serializes against workspace mutations, marks the source inactive for listing, and writes the `lead.merged` event atomically. It rejects chains and cycles by allowing only an active source without incoming references and an active survivor. No lead fields or prior events are copied, overwritten or deleted. Existing creation receipts remain on the original rows. Future timeline and conversion features must resolve canonical IDs through the recorded relationship.

V8 adds ordinary lead archival via `archived_at`. This is distinct from merge retirement and preserves record details and creation receipts. Active lists and duplicate lookup exclude both kinds of retirement. Ordinary archive filters omit merged rows, and the merge trigger rejects ordinarily archived sources and survivors. A canonical survivor can be ordinarily archived while its canonical references remain intact.

Lead identity changes and archival require the current positive version. Each successful write increments it and appends an audit event with the actor, request ID, version and changed field names. Intake provenance and the creation fingerprint remain immutable. Owner and admin can create unassigned leads. Manager and rep access remains limited to owned leads. A visible creation receipt survives ordinary archive. Future ownership transfer must keep the uniqueness guarantee while avoiding leakage of a receipt the caller can no longer see.

## Accounts and contacts

V9 adds separate account and contact records with forced row security, a tenant-scoped owner membership, a creation receipt and an optimistic version. A contact can link to a visible active account in the same workspace. The composite foreign key preserves tenant consistency, and archiving the account preserves existing links. New links to archived accounts are rejected. A metadata-only audit trigger writes in the same transaction as each successful mutation.

V10 checks visibility of the previous account before unlinking or replacing it. A caller with access to a contact may lack access to its account. Contact projections resolve the account ID through account row security. A null ID in the response means no visible link. A null ID on edit clears a visible link and preserves an inaccessible one. A caller must be able to see the prior account to replace the link. Apply this projection to future search, export and timeline queries as well.

The [API contract](../../packages/api-contract/openapi.json) defines lead, account and contact profile and archive requests. List endpoints accept state, ownership, a page limit from 1 to 100 and an exclusive record ID cursor within the selected visible set. Ordering is descending by creation time and ID. A stale write returns 409. A record outside the caller's scope returns 404. Deals depend on the pipeline and conversion work. Team shares and reassignment are tracked in M1-005.

## Sales teams and object access

V11 grants managers access to sales records owned by active members of their teams. Representatives can access their own records and explicit shares. Sharing grants the existing record editing and archive permissions. Workspace owners and administrators retain exclusive control of access and lead merges. A record with no owner is visible to owners, admins and explicitly granted sales editors. Delivery and read-only roles have no sales access.

Owners and admins manage sales teams through `/v1/workspaces/{id}/teams` and the record owner and shared editors through `/v1/workspaces/{id}/access/{kind}/{record}`. Both membership lists are sets of up to 100 active sales membership IDs. Updates replace the set and use the current version. Team names are unique within a workspace ignoring case. Revocation disables grants through the active membership check. A new membership cannot inherit grants from a revoked ID.

Record access updates bump the profile version. V11 logs grant changes, team changes and ownership transitions in the same transaction. The database checks owner reassignment privileges independently of profile edit permission. Record shares use generated foreign keys for tenant consistency. Access loss hides a prior creation receipt. The unique constraint prevents reuse, and the same creation request resolves to its original ID when visibility returns. V10 still governs changing an existing contact link.

## Custom fields

V12 allows up to 20 versioned definitions per workspace and record kind. Owners and admins manage them at `/v1/workspaces/{id}/fields/{kind}`. Types are text, decimal number, date, boolean and single choice. The server validates each supplied value against its definition. A definition's type is fixed, and an option in use cannot be removed. Changing a definition increments its version. A newly required field is enforced on the next profile write without rewriting historic records.

The record create and edit commands accept `customFields` entries containing `fieldId`, definition `version` and string `value`. A supplied list replaces the value set. Omitting it on edit preserves existing values. An empty list clears optional values. Missing required values reject the transaction. Profile version checks and creation replay apply to the entire command. Read values at `/v1/workspaces/{id}/fields/{kind}/records/{record}`. Archive keeps historical values readable where the parent is visible.

See [ADR 0003](ADR/0003-sales-access-and-fields.md) for visibility, storage and audit decisions.

A merge does not attest identity or transfer consent. Before enabling outbound activity for canonical records, reconciliation must consult the retained sources and resolve any conflicting or restrictive permission markers explicitly.

## Sales pipelines

V13 stores tenant-local pipeline definitions and immutable ordered stage revisions. Workspace creation and migration of existing workspaces seed the Agency template. Owners and admins can configure several pipelines through `/v1/workspaces/{id}/pipelines`. Sales roles can read the current revision. The list uses an exclusive pipeline ID cursor with up to 100 pipelines per page.

Stages have integer probabilities and a stable ID within the pipeline. A revision has one or more open stages followed by Won and Lost. Edits may rename and reorder stages and add open stages. They preserve existing stage IDs and outcomes so future deal history can refer to the original revision. The service and database check the stage sequence and retain every revision. Each revision writes a redacted audit event in the same transaction.

## Qualification and conversion

V14 records explicit qualification on the existing lead and advances its lifecycle version. Conversion locks the workspace, checks the current lead version and creates or reuses an authorized account and contact. It creates one deal at the first open stage of the chosen pipeline revision. The source lead and its history remain available. Converted leads cannot be archived by merging them into another lead.

Qualification, conversion and customer writes emit transactional audit records. A conversion receipt binds the idempotency key to the actor, lead and normalized request. The deal and receipt commit together. Receipt responses redact account, contact or deal IDs outside the caller's current access. New account names derived from a lead company are limited to the account name's 120-character limit. The lead retains the original value.

## Deals and stage history

V15 is the deal lifecycle migration. Deals retain their pipeline and related account/contact references. An authorized user can create a deal in the current pipeline's first open stage. Authorized sales users can change the title, record fields and stage or archive a deal using the current record version. Workspace owners and admins control assignment and sharing. Related account and contact IDs are filtered independently when reading the deal.

A stage move updates the deal and appends a history row in one transaction. The history references the exact stage revisions and retains closing information after later moves. Won requires an amount, a currency and a close date. Lost requires a reason. Reopening clears the current closing fields. The redacted audit stream records one event per lifecycle version, including the version consumed by an access change. V15 backfills the original stage and creation event from existing conversion receipts.
