# Phase 1: blockers for internal use · 30 December 2026

**Verdict: PASS. State: CODE READY.** Nothing here is STAGING VERIFIED or PRODUCTION AUTHORIZED.

## Exit checks on `026b276`

|Check|Where|Result|
|---|---|---|
|`make release`|[Hosted run 52741743223](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52741743223)|Exit 0. 49 Java unit, 140 integration, 52 web and 16 browser cases, no skips. Lines 91.30%, branches 77.03%. Both smoke tests passed|
|`scripts/restore-test.sh`|Windows workstation, PostgreSQL 18.7|Exit 0. Recovery 29.9 s, data gap 5.1 s on a 48 MB CRM and Keycloak copy|
|`scripts/load-test.sh`|Windows workstation, Ryzen 7 4800H, 16 GB|Exit 0. Read p95 30 ms and 26 ms, write p95 21 ms and 75 ms|
|Upgrade V17 to V21|Populated copy|Exit 0. Row counts unchanged|
|gitleaks on the new commits|Workstation|No leaks|

Make is not installed on the workstation, so the scripts behind the last two targets ran directly.

## Findings reproduced first

|Finding|Before|After|
|---|---|---|
|1A opt-outs|A refused person could be archived, entered again and drafted for email or a call|Blocked on every path, for every record of that person|
|1B AI jobs|A due job stayed queued after a restart|Killed mid-run, the packaged app finished the job after restarting with nobody signed in|
|1C backups|Both targets exited 2|Restore from encrypted files alone matches every table, policy, function and role|
|1D lead list|3,682 ms for 25 rows in a 100,000-lead workspace|89 ms|

Load testing found two more: duplicate review took up to 7 seconds, and a new representative waited 6.6 seconds for an empty list. Both are fixed. See [ADR 0019](../architecture/ADR/0019-list-performance.md). Visibility was compared before and after for six kinds of member and was identical.

## Not verified

- Backup units, off-site copy, alert delivery and WAL archiving on a Linux host. They need a real host and storage account.
- Recovery targets at production size. The drill used 48 MB.
- Load on production hardware, over real sockets or with Keycloak in the path.
- `CF-Connecting-IP` through a real tunnel.
- Live Gmail, real calls and real microphones. No provider was contacted.
- Spoken opt-out detection was tested with English text, not audio.

## Remaining risks

1. The repository is public and `main` is unprotected.
2. There is no staging environment, monitoring or tested rollback.
3. A message already handed to Gmail when an opt-out is saved may still arrive. The person saving it is told.
4. Backups can be written by anyone holding the public certificate, so off-site storage must be append-only or versioned.
5. V20 locks `leads` while it rewrites the table.
6. One AI job runs at a time across the application.
