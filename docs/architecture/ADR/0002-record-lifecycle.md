# ADR 0002 · Sales record lifecycle

Lead, account and contact mutations use the existing workspace transaction lock and role check. Each record has a version and an immutable creation receipt. Edits and ordinary archive require the version read by the caller. The operation updates the row and appends metadata audit in one transaction.

Lead edits replace the complete identity profile and preserve intake provenance, permission basis and verification. Ordinary archive preserves the row and its references. Merge retirement remains a separate state because a retired lead resolves to a canonical survivor. Existing canonical references remain valid when a survivor is ordinarily archived.

Accounts and contacts use separate tables. A contact can link to an account in its own tenant if the caller can see the account and it is active. Archival preserves existing links, allowing the historical association to remain inspectable where the account is visible.

The initial access model follows lead intake. Owners and admins can inspect and create unassigned records. Managers and reps operate on owned records. Team access, sharing and ownership reassignment belong to M1-005. Deal lifecycle depends on pipelines and conversion. See the [data model](../DATA_MODEL.md) for storage and API details.
