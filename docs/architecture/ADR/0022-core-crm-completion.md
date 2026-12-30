# Completing the core CRM

- **Activities are append-only.** Notes, calls and meetings keep their author and time, and a correction is a new entry. Linked records share one timeline through a function that returns IDs only, while row policies still hide each entry on a record the caller cannot see.
- **Tasks are separate from custom fields.** The older "Next follow-up" field still drives email and voice eligibility. Tasks do not grant or change outreach permission.
- **Assignment follows team structure.** A trigger enforces it as well as the service, so a direct database call cannot reassign outside it.
- **Imports reuse the job lease pattern** from [ADR 0017](0017-durable-agent-jobs.md), in their own table. Each lead commits with its row state and a key derived from the row. The schedulers have three threads so an AI job cannot hold up an import.
- **Imported people keep their opt-outs,** because suppression belongs to the address and not the lead.
- **Representatives cannot export.** The brief asked for exports limited by permission without naming roles. Owners, admins and managers were chosen because bulk copying is the main risk. The founder can change this.
- **Search scans under row-level security.** Text matching cannot use an index behind RLS. It stays under the 300 ms target at 100,000 leads. Consider a dedicated search index well before one million.
- **Cursors are signed** with a key held in memory, matching the lifetime of sessions. This replaces record IDs in `after` and is a breaking change for any other API client. None exists.
- **One audit view** reads every existing audit table instead of copying them.

"Recent views" from the blueprint is not built. It would store what each person looks at, and nobody has asked for that.
