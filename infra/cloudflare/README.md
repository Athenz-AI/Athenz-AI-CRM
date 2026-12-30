# Cloudflare staging runbook

This candidate serves the implemented CRM through one Java 21 process on a Linux host. Run cloudflared on the same host. The app listens only on 127.0.0.1:8080. Keep inbound origin ports closed. PostgreSQL and Keycloak are separate services. One process owns in-memory sessions, so a restart requires users to sign in again. Do not scale out before adding shared sessions or testing affinity and failover.

## Prepare the candidate

1. From a clean, bootstrapped checkout run `make release` on Linux with Docker, OpenSSL, Python 3, Java 21 and Node 26. It uses the local synthetic stack, plus a disposable TLS database and a discovery stub. Keep port 18081 free. Record the Git revision and the resulting SHA256SUMS from apps/api/target with the test evidence.
2. On an isolated staging host install Java 21 and cloudflared. Verify the release archive against an independently retained digest, then verify the JAR with `sha256sum -c SHA256SUMS` beside the original filename. Install it as root-owned /opt/athenz/crm.jar, mode 0644. Create two unprivileged system users and matching groups named athenz and athenz-migrate without login shells. Put both supplied units in /etc/systemd/system and reload systemd.
3. Provision a private PostgreSQL 18 database named crm. Review roles.sql (infra/docker in the repository) with the database administrator. On a new dedicated database run it once through psql with ON_ERROR_STOP enabled and separate randomly generated DB_PASSWORD and MIGRATION_PASSWORD supplied by a secret manager. Check the role grants against scripts/local-check.sh. Install the trusted public database CA at /etc/athenz/db-ca.pem. Require TLS at the database. Test a backup restore before changing an existing environment.
4. Use a dedicated Keycloak realm and confidential client crm with authorization code flow, verified email and exact redirect URI `https://crm.example.com/login/oauth2/code/keycloak`. Replace the domain everywhere. Restrict registration to approved staging identities. Never import the demo realm or local credentials.

## Separate credentials

Provision root-owned mode 0600 files outside the checkout through a secret manager. Use independent random secrets of at least 24 characters. Replace every example value. Keep the issuer reachable from both the origin and browser. Use a DNS hostname matching the database certificate.

`/etc/athenz/runtime.env`

```
APP_ORIGIN=https://crm.example.com
OIDC_ISSUER=https://id.example.com/realms/crm
OIDC_SECRET=<client-secret>
DB_URL=jdbc:postgresql://postgres.internal:5432/crm?sslmode=verify-full&sslrootcert=/etc/athenz/db-ca.pem
DB_PASSWORD=<runtime-password>
CRM_WORKSPACE_CREATORS=<founder@example.com>
```

`CRM_WORKSPACE_CREATORS` lists the verified addresses that may create workspaces, separated by commas. Leave it empty after the first workspace exists. `CRM_AGENTS_ENABLED`, `CRM_VOICE_ENABLED` and `CRM_GMAIL_ENABLED` default to `false`. Leave them out for the internal release.

The application reads the visitor address from `CF-Connecting-IP`, but only on connections from loopback. Cloudflare overwrites that header. Do not run another proxy or untrusted process on this host.

`/etc/athenz/migrate.env`

```
DB_URL=jdbc:postgresql://postgres.internal:5432/crm?sslmode=verify-full&sslrootcert=/etc/athenz/db-ca.pem
MIGRATION_PASSWORD=<migration-password>
```

Keep the tunnel disconnected. Start athenz-migrate.service once and check its exit status and migration history. Remove the migration environment file after use. Start athenz-crm.service. Confirm both /actuator/health/liveness and /actuator/health/readiness return UP over loopback. Check journal output for errors and accidental sensitive data. Never enable request or token logging.

## Configure the edge

Use a dedicated locally managed tunnel. Store its credential JSON outside the repository, readable only by the connector. Replace the UUID and both hostname entries in config.yml and install it under /etc/cloudflared. Run `cloudflared tunnel --config /etc/cloudflared/config.yml ingress validate`. Test routes using `ingress rule https://crm.example.com/v1/session` in place of `ingress validate`. Verify the health path and unknown hosts match 404 rules.

In the staging zone enable HTTPS redirects, set a [Bypass cache rule](https://developers.cloudflare.com/cache/how-to/cache-rules/settings/) for the entire CRM host, disable HTML or script injection and apply login rate limits. Restrict staging to testers. After approval route the hostname to the tunnel and start the connector with the validated config. Avoid a parallel public origin DNS record. See [Cloudflare origin guidance](https://developers.cloudflare.com/tunnel/troubleshooting/https-origins/).

## Acceptance and rollback

- Check HTTPS, certificate trust and redirect destinations. Require 404 for public /actuator/health, 401 for anonymous /v1/session, and no cache hits for authenticated responses across two separate users. Inspect Secure, HttpOnly and SameSite=Lax cookies.
- Use synthetic accounts to exercise login, invitations, tenant isolation, CSRF rejection, sign-out, revocation and a fresh session. Verify that the UI handles expiring authentication. Test writes through the tunnel with real browser payloads.
- Alert on readiness loss, tunnel disconnects, elevated API errors, authentication failures, database saturation and backup failures. Assign owners and test delivery.
- On failure isolate the tunnel, drain writes and stop the service. Roll back to the previous verified JAR only after checking schema compatibility. Otherwise restore the pre-change snapshot to an isolated database, reconcile post-snapshot writes and obtain approval before switching. Re-run acceptance before reconnecting. Never clean Flyway history.
- Keep customer traffic closed until feature acceptance, security review, capacity testing, recovery and rollback drills, and release approval for this revision and environment are documented.
