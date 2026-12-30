# Customer launch controls

The founder approved seven items for launch on 30 December 2026 and deferred proposals, handoff, evidence, message logging, API keys, billing and AI.

- **Erase in place.** Deleting rows would break history, totals and links. Content is removed from a person's leads, contacts, notes, tasks, drafts, custom fields and import rows, including notes on their deals. The rows stay with the name "Erased person".
- **Opt-outs survive erasure** as a digest per workspace. Without this, a deleted person could be imported and contacted again.
- **`erased_at` is the switch.** The audit triggers accept an erasure only through that column, and the runtime role cannot write it.
- **Privacy ledger.** Erasures, opt-outs and closures are copied off the host with the backups as IDs and digests, and replayed onto a restored copy. This is the only way a restore to an earlier time can respect later requests.
- **Retention is off by default.** An owner turns it on. It skips anyone linked to an active record or deal. Suggested periods need legal confirmation.
- **Closure takes thirty days** and then deletes every row of the workspace. A test compares the table list with the database catalog so that a new table cannot be missed.
- **Limits live in the database** and only an administrator can change them. Starting values are 25 members, 50,000 records and 20 uploads a day.
- **The dashboard counts open deals** and does not value them, because this CRM records amounts only when a deal is won.
- **No operator access.** Support works from reference numbers. There is no impersonation feature to misuse.
