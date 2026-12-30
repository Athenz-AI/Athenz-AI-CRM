# List performance under row-level security

Forced RLS stays. These rules keep it fast.

- **One index check per key.** `possible_duplicate` used one `EXISTS` with four conditions joined by `OR`, which scanned the workspace for every row. It is now four checks that use the existing partial indexes.
- **Evaluate grants once.** Policies called `sales_granted()` for every row. `granted_records()` and `granted_owners()` return the same grants as sets, so each query evaluates them once. Update policies keep `sales_granted()` because they touch one row.
- **Index plain columns.** RLS cannot push a function that is not leakproof into an index. `left(company_key,3)` was ignored for that reason. The generated `company_prefix` column uses plain equality.

V20 rewrites `leads` once to add the generated column and takes an exclusive lock while it runs. Apply it in a maintenance window.

## Measurements

Windows 11 laptop, Ryzen 7 4800H, 16 GB, PostgreSQL 18.7 with default settings, connection pool of 10. `make test-load` runs 300,000 synthetic leads through the full request path except the network socket and identity provider. Each user sends about one request a second.

|Measure|Before|After|
|---|---|---|
|Lead list, 100,000-lead workspace, single query|3,682 ms|89 ms|
|Lead list for a new representative who owns nothing|6,637 ms|42 ms|
|Deal list for the same person|7,182 ms|26 ms|
|Duplicate review, slowest under load|7,086 ms|113 ms|
|Read p95, 100 users in 20 workspaces|563 ms|52 ms|
|Read p95, 20 users in the large workspace|1,325 ms|72 ms|
|Write p95, worst case|229 ms|32 ms|

The before figures for load used a slightly different mix of users. Visible leads, accounts, contacts, deals and duplicate flags were identical before and after for six kinds of member. Repeat the test on the staging host.
