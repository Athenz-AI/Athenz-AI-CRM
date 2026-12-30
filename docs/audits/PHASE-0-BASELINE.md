# Phase 0 baseline · 30 December 2026

**Update: PASS.** [Hosted run 52729316930](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52729316930) later passed `make release` in full, and the fix merged as `3d0cc23`. The record below is the state before that run.

**Verdict at the time: BLOCKED.** The untouched commit `994a1374235ced1b542e1c9805318017a790b467` fails its release gate on branch coverage. Commit `564e51e` fixes that in every check that runs on this workstation. The full `make release` has not run on the fix because Docker is unavailable here and the branch has not been pushed.

## Untouched commit

|Check|Where|Result|
|---|---|---|
|`make bootstrap`|[Hosted run 52489968762](https://github.com/Athenz-AI/Athenz-AI-CRM/actions/runs/52489968762)|Passed|
|`make release`|Same run|Exit 2 at `scripts/evidence.py`: branch coverage 916/1231 = 74.41%, required 75%. Lines 1610/1763 = 91.32%|
|Test cases|Same run|218 passed: 48 Java unit, 108 integration, 47 web unit, 15 browser|
|Release and Google smoke tests|Same run|NOT RUN. The gate stopped first|
|`make bootstrap`, `make release`|Windows workstation|NOT RUN. No Docker, and WSL is disabled|
|Component checks, native services|Windows workstation|The same 218 cases passed, with the same line and branch counts|

The preceding commit `fcc5b19` passed hosted CI. Earlier notes record 75.14% branch coverage on the original workstation. A likely cause of the gap is the optional speech models installed there, which exercise voice code that a clean checkout skips. This was not confirmed.

## Fix

Four AgentIT cases cover refusals that had no test. No production code or threshold changed.

- Consent without a due follow-up, a deliverable address or a phone channel is refused. So are duplicates.
- Malformed requests and reviews leave a queued run unchanged.
- Cancelling during generation discards the late draft.
- A seventh active run for one member returns 429.

|Check on `564e51e`|Result|
|---|---|
|Contract, shell syntax, Biome, TypeScript, npm audit (high)|Exit 0, zero vulnerabilities|
|Maven `-Pbundle clean verify` on a fresh database|Exit 0, 48 unit and 112 integration cases|
|SQL audit checks from `scripts/integration.sh`|Exit 0|
|Web unit tests|47 passed|
|Packaged browser tests|15 passed|
|`scripts/evidence.py`|Exit 0. Lines 1612/1763 = 91.44%, branches 935/1231 = 75.95%|
|`make release`, including both smoke tests|NOT RUN|
|`scripts/local-check.sh` storage and role checks|NOT RUN locally. Passed in hosted bootstrap on the untouched commit|

Native substitutes: PostgreSQL 18.7 and Keycloak 26.8.4, matching the pinned versions, with Node 26.15.1 where CI pins 26.14.0. Biome was called from bash because npm on Windows does not expand `*.ts`. These runs do not replace the gate.

## Secret scan

gitleaks 8.30.1 scanned all 37 commits, including merge diffs, and the current tree. One hit: `generic-api-key` at `apps/api/src/test/java/ai/athenz/crm/agents/AgentIT.java:34`, first added in `994a137`. It is a patterned placeholder in a test, not a live credential. No environment, key, dump or log file was ever committed apart from `.env.example`. The scan covers Git content only, not Actions logs or artifacts.

## Repository exposure

The repository is **public**. The GitHub API and `git ls-remote` both answered without credentials. `STATUS.md` previously said private. `main` has no branch protection, and GitHub secret scanning and push protection are off. Nothing was changed. Treat the code, history and audit documents as already disclosed.
