# Athenz CRM

Agency sales CRM under development. The M0 application supports identity and workspace administration. See [status](STATUS.md), [acceptance](docs/audits/M0-ACCEPTANCE.md), [roadmap](ROADMAP.md), [tasks](TASKS.md) and [requirement coverage](docs/product/REQUIREMENTS.md). Use synthetic data only.

## Run locally

Use a Linux host with Bash, Make, Java 21, Node 26.14.0 and npm, Docker with Compose, OpenSSL, curl with SigV4, psql, Python 3 and Chromium system libraries. The Maven 3.10.0 wrapper and npm lockfile are included. Allow ports 5174, 8081, 8180, 5434 and 8333 on loopback. See [infrastructure](infra/README.md) for pinned images and secret handling.

```sh
make bootstrap
make verify-milestone
make dev
```

Bootstrap generates local secrets, starts services, checks private object access and database roles, installs dependencies and Chromium headless shell, validates Flyway and seeds two workspaces. On Linux hosts missing browser libraries install them with the Playwright system dependency command for your distribution. The project keeps build caches and temporary files in .local/tooling. Compose stores application data under .local. On this workstation the checkout and both directories are on /mnt/D. Run tools through Make or source scripts/tooling-env.sh from the repository root before running npm or Playwright directly. Use scripts/maven.sh for Maven commands. Run verification with the app stopped. It starts a temporary API and frontend and exercises two real local Keycloak logins. The browser test creates synthetic workspaces in the local demo database. Use a fresh Compose project for independent checks.

Open [Athenz](http://localhost:5174) using localhost for the registered callback. Sign in with alice@example.test or bob@example.test using the local DEMO_PASSWORD value from the private .env file. In separate browser profiles create a workspace, invite the other address and share the workspace ID manually. Join from the second session, then revoke from the owner's view. CRM sign-out ends the app session. Close the browser profile to clear identity provider state. No email is sent. Workspace and member pages contain up to 100 entries.

Stop development with Ctrl+C, then `docker compose stop`. Never check in credentials or repoint local scripts to customer infrastructure.

## Commands

|Target|Purpose|
|---|---|
|make lint / make typecheck|Java compiler warnings as errors, Biome, shell syntax and strict TypeScript|
|make contract|Compare reviewed OpenAPI output with the generator, Spring paths and record field names|
|make test / make build|Java and browser component tests, or package API with Java unit tests and build SPA|
|make test-integration|New isolated PostgreSQL database, migrations, Java unit and integration tests, coverage, independent audit query and database cleanup|
|make test-security|Integration tests plus live infrastructure checks and npm audit|
|make test-e2e|Build then run the Chromium workspace journey|
|make migrate / make seed-demo|Apply and validate local migrations or run the idempotent synthetic seed|
|make verify-milestone|M0 local CI checks with report and coverage validation|

Future targets test-ai-eval, backup, restore-test and test-load exit with a nonzero unavailable status. The [operations runbook](docs/engineering/OPERATIONS_RUNBOOK.md) describes their planned gates. Do not use this configuration for staging or production.
