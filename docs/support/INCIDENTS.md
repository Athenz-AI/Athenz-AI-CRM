# Incident plan

Draft for the founder to approve. Use it with the [operations runbook](../engineering/OPERATIONS_RUNBOOK.md).

## Roles

|Role|Who|Does|
|---|---|---|
|Incident lead|**DECIDE** a name and a backup|Decides, keeps the timeline|
|Engineer|**DECIDE**|Diagnoses and fixes|
|Customer contact|**DECIDE**|Sends every update|
|Privacy lead|**DECIDE**|Judges personal data exposure with legal advice|

One person may hold two roles. The incident lead should not also be the engineer.

## Levels

|Level|Example|First customer update|
|---|---|---|
|1|Data seen by the wrong customer, data loss, everyone locked out|Within 1 hour|
|2|A main feature fails for many customers|Within 4 hours|
|3|A small fault with a workaround|In the ticket|

## Steps

1. **Contain.** For suspected data exposure, take the CRM offline before investigating. For a leaked secret, rotate it with `rotate-secret.sh`.
2. **Record.** Start a timeline in UTC. Keep logs. Copy no customer data into it.
3. **Tell customers** what is affected, what is not known yet and when they will next hear from you. Do not guess at a cause.
4. **Fix** with a tested release or `deploy.sh rollback`. Restore only into a new database, then replay the privacy ledger.
5. **Check** with the staging smoke test, then watch the monitor for an hour.
6. **Notify.** The privacy lead decides with legal advice whether regulators or people must be told. Some laws allow very little time, so call the adviser the same day.
7. **Review** within five working days: what happened, why, and what changes. Every fix gets a regression test.

## Messages

> **Investigating.** Some customers cannot [action] since [time]. We are working on it. Next update by [time].

> **Identified.** The cause is [plain cause]. Your data is [safe / being checked]. Next update by [time].

> **Resolved.** [Action] works again since [time]. It was down for [duration]. We will share what we are changing by [date].

> **Data incident, owners only.** On [date] we found that [what happened]. It affected [which data] in your workspace. We have [action taken]. You should [action]. Contact [name] directly at [address].

Rehearse a level 1 incident before the first customer and once a quarter afterwards.
