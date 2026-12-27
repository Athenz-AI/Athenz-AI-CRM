# Working in Athenz CRM

Read STATUS.md and the latest acceptance report, inspect git status and confirm the current gate before changing code. The [engineering contract](Athenz_CRM_Codex_Master_Developer_Prompt.md) and [product baseline](docs/product/Athenz_AI_CRM_Market_Research_and_Developer_Blueprint.md) govern work. Preserve user changes and record decisions in docs/architecture/ADR.

Keep code and verification phases separate. Add observable negative regression cases for defects. Run focused checks and then make verify-milestone from a bootstrapped development checkout. Update task, requirement, audit and status evidence at checkpoints. Stop at a failed or blocked gate. Never waive security tests, expose secrets, contact customers, enable real provider operations, incur spend, publish or deploy without authorization.

Use only generated synthetic local identities. Route authorization through transactional services. Scope all tenant records, relations and indexes. Keep existing Flyway migrations immutable. Never read the full .env into reports or print resolved Compose configuration.

For this workstation, keep project files, data and caches under /mnt/D/Athenz AI CRM. Use the tooling paths exported by scripts/tooling-env.sh. Attribute new commits to PRABHUSIDDARTH and include the trailer `Co-authored-by: Codex <codex@users.noreply.github.com>`. Preserve previously recorded commit IDs and their acceptance evidence.

## Frontend layout contract

- Use shrinkable grid tracks (`minmax(0, ...)`) for content columns. Scope list-row grids to their owning component; do not apply a fixed grid to every `li`.
- Lead cards use three columns by default, two at widths up to 1100px, and one at widths up to 740px. Duplicate review and source details span the full card below its summary. Candidate rows switch to one column on mobile.
- Keep the shell at 260px sidebar above 1000px and 220px through 740px; it stacks at 740px and below. Workspace and navigation labels may wrap. Action labels remain on one line and retain the shared 3px `:focus-visible` outline.
- Lead/candidate names and company names clamp to two lines in list surfaces. Email values use ellipsis within their track. Keep complete content available in the DOM and with a title; confirmation identity cards show complete available values.
- Candidate UUIDs display as the first eight and final four characters with an ellipsis. The `Copy ID` control copies the full value. Its accessible name includes the visible `Copy ID` text, and the survivor action’s accessible name includes visible `Keep this lead` text, followed by the record identity.
- Keep `DuplicateReview`, `CopyLeadId` and `MergeRecord` behavior in the lead UI. Confirmation separates “Record to keep” and “Record to archive”; preserve the existing confirm/cancel mutation semantics. Do not move business logic into CSS.
- Run the responsive long-value Playwright test at 1920, 1440, 1280, 1024, 768 and 390px. Run `make verify-milestone` before pushing. Do not mark the full browser regression green based on the focused layout test alone.
