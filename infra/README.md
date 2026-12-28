# Local infrastructure

These containers are for synthetic development and CI on a trusted machine. Each has its own bridge network and publishes only to IPv4 loopback. Do not expose the ports through a tunnel, attach unrelated containers or reuse these secrets anywhere. All three images are digest pinned in [compose.yaml](../compose.yaml).

Run from the repository root with Bash, Docker Compose v2+, OpenSSL, psql 18, Python 3 and curl with SigV4 support.

```sh
scripts/local-init.sh
docker compose up -d --wait --wait-timeout 240
scripts/local-check.sh
```

Initialization creates a private ignored `.env` only when absent. The example documents names. Leave values generated and keep the file private. Run on a filesystem supporting POSIX permissions. A developer with Docker access can read container environments. Avoid sharing resolved Compose config, logs, traces or shell history containing values. For a local shell that needs the environment, use `set -a; source .env; set +a` after checking that the file is trusted. Run `docker compose ps` for health. Stop with `docker compose stop`.

| Service | Version and contract |
|---|---|
| db | [PostgreSQL 18.7 Alpine](https://github.com/docker-library/docs/blob/master/postgres/README.md) on 127.0.0.1 port 5434, database crm. The private .local/postgres bind mount stores data in the checkout. Only empty clusters run roles.sql. The bootstrap postgres user is for initialization. Use crm_migrator with MIGRATION_PASSWORD for Flyway and crm_app with DB_PASSWORD for requests. Only the migrator owns the public schema. Migrations must explicitly grant runtime privileges. |
| identity | [Keycloak 26.8.4](https://github.com/keycloak/keycloak/releases/tag/26.8.4) imports [a realm using environment placeholders](https://www.keycloak.org/server/importExport). Issuer http://localhost:8180/realms/crm with confidential client crm and OIDC_SECRET. Exact callback http://localhost:5174/login/oauth2/code/keycloak. The synthetic verified users alice@example.test and bob@example.test share DEMO_PASSWORD. No live mail. Local identity state lives in .local/keycloak-h2. Local HTTP and development mode require a separate managed TLS and MFA setup before staging. |
| storage | [SeaweedFS 4.59](https://github.com/seaweedfs/seaweedfs/tree/4.59) in mini mode using ignored .local/objects under the current UID and GID. S3 path-style endpoint http://127.0.0.1:8333, bucket crm-private. S3_ACCESS_KEY and S3_SECRET_KEY are bootstrap credentials. M2 must provision narrower permissions, validate ownership and implement expiring authorized access before accepting documents. |

The smoke test checks database privileges using both logins, the issuer, anonymous listing and object denial, signed listing and a signed write/read/delete cycle. It does not replace browser login, RLS tests or cross-tenant object access tests.

PostgreSQL keeps its original passwords after volume initialization. Keycloak skips an existing realm. Rotating credentials requires coordinated database role changes and identity client updates. Use a separate clean checkout, new Compose project name and an empty .local directory for a clean bootstrap after stopping the original stack. Never remove existing volumes as a startup workaround.

When moving an existing named PostgreSQL volume, stop the database, copy the PostgreSQL 18 data directory with ownership and permissions preserved, and verify startup and record counts before discarding the source. The initializer detects the old named volume if the destination cluster is absent. Keep the database owner directory private. The bind mount requires a filesystem that supports PostgreSQL ownership, permissions, file locks and durable writes. Docker itself maintains its image cache and container metadata on its configured host data root.

### Local sign-in theme

Compose mounts the Athenz theme read-only. It inherits the Keycloak login form and changes presentation only. The CRM web server on localhost port 5174 proxies API, login and logout requests to the local Spring application on port 8081. The registered redirect URI must also match the existing Keycloak client if reusing a realm imported before this port change. Keycloak skips existing realms on startup. Update the local client callback in that case and preserve the existing realm data.
