# HTTP API v1

Read the [OpenAPI contract](../../packages/api-contract/openapi.json) and [validated web client](../../apps/web/src/api.ts). Regenerate with `python3 scripts/contract.py`. Run `make contract` plus the web tests to compare endpoint paths, response fields, wire types, enum sets and UUID formats. Request constraints and authorization require separate negative tests.

1. Navigate to /oauth2/authorization/keycloak. Spring redirects to the configured issuer and verifies the callback. All v1 operations require the application session and a verified email. GET /v1/session returns email, a CSRF token and active workspace memberships.
2. Provide X-CSRF-TOKEN on mutations, including POST /logout. Send application/json bodies on v1 POST requests and include a fresh UUID Idempotency-Key per logical operation. Keep it unchanged across uncertain retries. Successful POSTs return an id. Workspace creation returns the workspace ID. Invitations and acceptance return membership IDs. Authorization precedes replay. Changed content conflicts with the recorded key.
3. GET /v1/session accepts an exclusive after UUID or inclusive focus UUID, never both. The latter positions the list at a newly created or joined workspace. GET /v1/workspaces/{id}/members optionally filters by lowercase email prefix q and accepts after. Pages are sorted by ascending UUID and bounded to 100. Use the last ID for the next page. A full page can be followed by an empty page. Cursors are ordering bounds only.
4. POST /v1/workspaces/{id}/members creates an email-bound invitation without dispatching mail. The intended verified user submits an empty JSON object to POST /v1/workspaces/{id}/accept. DELETE /v1/workspaces/{id}/members/{member} revokes active or pending access and returns 204. An expired invitation must be withdrawn before retrying with a new key.
5. Treat 401 as a sign-in requirement, 403 as denied privilege or CSRF failure and 404 as unavailable or invisible. Invalid input returns 400, idempotency or uniqueness conflicts 409, oversized requests 413 and session rate limits 429. Use the generated X-Request-ID for triage. The API envelope contains code, message and request_id. Never log bodies, cookies or authorization headers. The session limit is 120 API calls per minute. Send bounded JSON with Content-Length up to 16 KiB.

These are browser endpoints. Machine credentials, public API integrations, multi-node rate limits, sales records and outbound operations are deferred per the tracker.

## Manual lead intake

|Method and route|Behavior|
|---|---|
|POST /v1/workspaces/{id}/leads|Creates a lead assigned to the caller. Requires CSRF and a UUID Idempotency-Key. Returns 201 with the lead ID. Retry with the same accepted payload and key returns the same ID. Key reuse with different values returns 409.|
|GET /v1/workspaces/{id}/leads|Lists up to 25 visible leads, newest first. Send the X-Next-Cursor response header as `after` for the next page. See Signed paging.|
|GET /v1/workspaces/{id}/leads/{lead}|Returns the visible lead and its duplicate indicator. An inaccessible lead returns 404.|

Name, source, capture channel, source details and permission basis are required. Company, email, phone and domain are optional. If supplied, phone must include a country code and normalize to E.164 syntax. The API preserves submitted display values after trimming outer whitespace and stores separate matching keys. Every lead starts UNVERIFIED. The permission basis describes the operator's recorded information and does not authorize messaging. The server accepts neither a tenant override nor an actor or verification status from the body.

Workspace owners and admins can see all workspace leads. Sales managers and reps can create and see their assigned leads. Team and shared record grants will extend visibility once their models exist. Delivery and read-only/finance roles have no lead intake permissions. An unknown or revoked workspace membership returns 404, while a current membership with an ineligible role returns 403.

The duplicate indicator is true when another visible lead matches the normalized email, phone, company domain or company name. These are review signals, including when businesses share contact details. No automatic merge or deletion occurs. Field validation errors use INVALID_LEAD with field, safe message and request ID. See the versioned OpenAPI definition for exact fields and choices.

### Candidate review

GET /v1/workspaces/{id}/leads/{lead}/candidates returns at most 10 visible candidates and one reason per candidate. Exact normalized email, phone, domain and company matches take priority. Similar company suggestions use one insertion, deletion, substitution or adjacent transposition. The query checks up to 50 recent visible company names that share the first three normalized characters and are at least six characters long. A candidate is a review signal and carries no verification status. The list badge continues to indicate exact matches. The review control can also find similar names when the badge is absent. Cross-workspace and inaccessible source leads return 404.

### Explicit lead survivor selection

`POST /v1/workspaces/{id}/leads/{lead}/merge` treats the path lead as the source. Send `survivorId` and the literal `confirmation` value `MERGE`, plus CSRF and a UUID Idempotency-Key. Only active workspace owners and admins can merge. Success returns 200 with the original `sourceId` and `survivorId`. The survivor is unchanged. The source stays readable under the existing visibility rules with `merged: true`, and is omitted from active lists and candidate searches. Creation retries still return the original source ID.

Identical merge retries by the same authorized actor return the recorded pair. Changed key reuse, an already merged record, and an attempt to make an existing canonical survivor into a source return 409. Inaccessible IDs return 404, insufficient role returns 403, and missing confirmation or self-merge returns 400. Matching is advisory. No candidate action merges until the operator chooses a survivor and confirms.

## Signed paging

Leads, accounts, contacts, deals, tasks, timelines, import rows and audit events return `X-Next-Cursor` when another page exists. Send it back unchanged as `after`. A cursor is valid for the same person, workspace, list and filters only. Anything else returns 400, including a record ID. It stores the position, so archiving the last row does not break the next page. Cursors stop working when the server restarts. Page sizes are 1 to 100.

## Activities, tasks, search, files and audit

- Activities are append-only and cannot be dated in the future. A timeline includes linked records from conversion, merges and account membership, limited to those the caller can see.
- Owners and admins assign tasks to anyone in sales, managers to themselves and their team, representatives to themselves. Editing a task away from yourself can return 204, because you may no longer see it.
- Search is a POST so that names and addresses stay out of URLs. Totals count only visible records.
- Upload a CSV body with `X-File-Name`, then call `check`, `start` and, if needed, `cancel` or `retry`. `check` writes no leads.
- Export returns CSV to owners, admins and managers. Custom fields are not exported.
- The audit list is for owners and admins. It names changed fields and never shows values.

## Dashboard, privacy and limits

- `GET /v1/workspaces/{id}/dashboard?days=30|90|365` counts only records the caller can see, in the workspace time zone. Won amounts are decimal strings per currency and are never combined.
- `POST .../erasures/{leads|contacts}/{record}` with `{"confirmation":"ERASE"}` removes a person from every linked record. Owners and admins only. It returns 204 and cannot be undone.
- `PUT .../retention` sets automatic erasure of archived people, or `null` to turn it off. Owners only.
- `POST .../closure` needs the exact workspace name and deletes the workspace after thirty days. `POST .../closure/cancel` stops it until then. Owners only.
- `POST .../archive` returns a ZIP with one JSON Lines file per table. Owners only, and audited.
- `GET .../usage` shows records and members against their limits. An action over a limit returns 409 with `LIMIT_REACHED`.
