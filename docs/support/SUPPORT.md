# Customer support

Draft for the founder to approve. Fill in every item marked **DECIDE** before the first customer.

## Promise to customers

|Topic|Proposed|
|---|---|
|Contact|**DECIDE** one support address|
|Hours|**DECIDE**, for example Monday to Friday, 10:00 to 18:00 IST|
|First reply|Service down: 1 hour in support hours. Anything else: 1 working day|
|Status updates|**DECIDE** a status page hosted away from the CRM server|

Do not promise an availability figure until monitoring has measured one.

## Rules for staff

1. **Nobody at ATHENZ can open a customer's workspace.** There is no operator login or impersonation. Do not ask for a password, a one-time code or a screenshot with personal data.
2. Ask for the **reference** shown in the error message, the time and what the customer was doing. The reference finds the log line, which holds a route, status and duration only.
3. To look at a record together, ask the customer to share their screen.
4. If a customer invites a support person as a member, they choose the role, it appears in their audit log, and they should remove it afterwards. Record who, why and when in the ticket.
5. Never query customer data in the database. An incident may need an exception. The founder approves it in writing first, for one workspace, one reason and one day.

## Common requests

|Request|Answer|
|---|---|
|Get all my data|Settings, Data and privacy, Download all data. Owners only|
|Delete a person|Open the lead or contact, Erase person. Owners and admins. It cannot be undone, and backups expire within 30 days|
|Delete everything|Settings, Data and privacy, Close workspace. It takes effect after 30 days and can be stopped until then|
|Someone left our team|Settings, revoke the member. Their tasks stay visible to administrators, who can reassign them|
|The owner has left|Verify the request through a second known contact and the company's own domain. The founder decides. There is no self-service transfer|
|Lost phone with one-time codes|Verify identity, then remove the old code in Keycloak. They set up a new one at the next sign-in|
|We reached a limit|Agree the new limit, then follow the operator steps in `infra/deploy/README.md`|
|This person must not be contacted|Record opt-out on the lead or contact. It covers every record with that address|
|Restore something we erased|Not possible by design. Never restore a backup to undo an erasure|

## Someone writes to us about data a customer holds

The customer decides what happens to that data. Pass the request to the workspace owner within two working days and tell the person that you did. Do not confirm whether a record exists.
