# Phase 2: staging and operations · 30 December 2026

**Verdict: PASS for the tooling. State: CODE READY.** Not STAGING VERIFIED: no real host exists. Not PRODUCTION AUTHORIZED.

## Go or no-go for the internal release: NO-GO today

|Condition|State|
|---|---|
|Release gate on the exact commit|Met on `eb1388a`|
|Deployment, rollback, identity, rotation and monitoring|Rehearsed on a workstation, not on a host|
|Staging smoke test from outside|Not run. Needs a host, a domain and a tunnel|
|Backup, off-site copy and restore on the host|Not run|
|Every alert has a named owner and reaches that person|Not met|
|Repository private and `main` protected|Not met|
|Founder approval for one commit and environment|Not given|

It becomes a GO for about eight internal users, with AI, voice and Gmail off, once every row is met.

## Evidence

|Check|Where|Result|
|---|---|---|
|`make release`|[Hosted run 52761403570](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52761403570), `eb1388a`|Exit 0. 49 Java unit, 140 integration, 52 web and 16 browser cases. Lines 91.03%, branches 76.34%. Security scan and both smoke tests passed|
|`scripts/staging-rehearsal.sh`|Windows workstation|Passed. PostgreSQL 18.7 with TLS, Keycloak 26.8.4 in production mode, the packaged JAR and a stand-in tunnel|
|Upgrade V17 to V22|Populated copy|Exit 0. Row counts unchanged|
|Dependencies|Both platforms|106 shipped packages, no known vulnerabilities|
|Secret scan|Workstation, full history|No leaks. One reviewed test placeholder is ignored by fingerprint|

An earlier run, [52760679065](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52760679065), failed because new scripts were not marked executable. `load-test.sh` from Phase 1 had the same fault, so `make test-load` would have failed on Linux until now.

## What the rehearsal proved

- Tampered, re-signed, incompatible and unbacked releases are refused. A failed migration leaves the running release alone. An unhealthy release is replaced by the previous one.
- Sign-in, roles, workspace isolation, CSRF, revocation, sign-out and forged sessions behave correctly through the tunnel.
- An account without a one-time code cannot enter. Weakened Keycloak settings are reported and repaired.
- People stay signed in while Keycloak is down. A database outage gives a plain error, raises an alert and recovers without a restart.
- Both runtime secrets rotate and the old database password stops working.

It also found that Keycloak stores a partial one-time-code policy and then fails every read of the realm. The script now sends the whole policy.

## Not verified

- systemd units, Cloudflare, public DNS, certificates and a second machine
- The 15-minute idle expiry through the smoke test
- Real alert, email and off-site backup delivery
- A Keycloak version upgrade
- CI signing and full-history scanning in CI. The current GitHub login lacks the `workflow` scope. CI scans only the newest commit
- An unattended restart after a host reboot

## Remaining risks

1. The repository is public and `main` is unprotected.
2. One host is a single point of failure, and only an outside heartbeat can report its loss.
3. Restarts sign everyone out, and the CRM cannot start while Keycloak is down.
4. Counters for sign-in limits reset on restart.
