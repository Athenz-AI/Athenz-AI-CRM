# Working in Athenz CRM

Read STATUS.md and the latest acceptance report, inspect git status and confirm the current gate before changing code. The [engineering contract](Athenz_CRM_Codex_Master_Developer_Prompt.md) and [product baseline](docs/product/Athenz_AI_CRM_Market_Research_and_Developer_Blueprint.md) govern work. Preserve user changes and record decisions in docs/architecture/ADR.

Keep code and verification phases separate. Add observable negative regression cases for defects. Run focused checks and then make verify-milestone from a bootstrapped development checkout. Update task, requirement, audit and status evidence at checkpoints. Stop at a failed or blocked gate. Never waive security tests, expose secrets, contact customers, enable real provider operations, incur spend, publish or deploy without authorization.

Use only generated synthetic local identities. Route authorization through transactional services. Scope all tenant records, relations and indexes. Keep existing Flyway migrations immutable. Never read the full .env into reports or print resolved Compose configuration.

For this workstation, keep project files, data and caches under /mnt/D/Athenz AI CRM. Use the tooling paths exported by scripts/tooling-env.sh. Attribute new commits to PRABHUSIDDARTH and include the trailer `Co-authored-by: Codex <codex@users.noreply.github.com>`. Preserve previously recorded commit IDs and their acceptance evidence.
