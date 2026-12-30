# Outreach opt-outs

An opt-out belongs to a person, not to one lead row. `outreach_events` is an append-only record of the channel, reason, actor and time. `outreach_suppressions` holds the active keys: lead ID, contact ID, normalized email and normalized phone. One event suppresses every key reachable from the record through merges and conversions. Later leads with the same address or number are therefore blocked, and editing an address does not clear an opt-out.

- `AgentService.facts` is the single check for email drafts, voice scripts, live turns, approvals and Gmail sending. It reads `outreach_blocked`, a fixed function that returns only true or false.
- Any sales member who can open the record may add an opt-out. Only an owner or admin may lift one, with a reason and at least eight characters of new evidence. Reasons can describe hidden records, so history is limited to owners and admins.
- Lifting clears the keys reachable from that record now. An address the record used before an edit stays suppressed.
- The insert trigger cancels matching queued, running, review and approved email and voice runs for every member. It is `SECURITY DEFINER` because runs are private to each actor. The runtime role cannot read or write suppressions directly.
- "Do not contact" counts as an opt-out when a lead is created or changed. V18 carries existing ones forward. `PATCH /leads/{lead}/permission` changes the basis with a version check and evidence, and never lifts an opt-out.

## Race between an opt-out and a send

Both take the workspace lock. A send commits `PENDING`, repeats every check, then commits `SENDING` before it calls Gmail.

|Opt-out commits|Outcome|
|---|---|
|Before `SENDING`|Reservation and run become `CANCELLED`. Nothing is submitted|
|After `SENDING`|That one message may be delivered. The response reports `inFlight`, and later messages are blocked|

A spoken opt-out stops the assistant and asks the host to save it. A transcript never records one by itself, because recognition can be wrong. Phrase detection is English only.
