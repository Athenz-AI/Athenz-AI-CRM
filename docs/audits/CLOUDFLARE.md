# Cloudflare staging candidate

## Integration with M1-009

The first merged run timed out when the revocation test looked for a workspace on the first page after reload. The test now follows workspace pagination. The full rerun passed 42 Java unit, 99 integration, 36 frontend and 11 Chromium tests. The production smoke test passed through V15. The merged log is .local/merged-release.log. M1-010 through M1-018 remain open.

## Original M1-007 candidate

Local release gate passed. Customer release is blocked. The implementation covers the CRM through M1-007. The remaining M1-008 through M1-018 tasks include conversion, deals and data transfer. See M1-ACCEPTANCE.md and ROADMAP.md for outstanding work.

- `make release` ran the full milestone gate. All 42 Java unit, 80 PostgreSQL integration, 33 frontend and 9 Chromium cases passed without skips. JaCoCo measured 94.73% line and 78.64% branch coverage. The Chromium suite used the packaged frontend, local Keycloak and synthetic accounts.
- The production smoke test migrated a disposable TLS PostgreSQL 18 database through V13. The process refused a runtime role with BYPASSRLS and accepted the restricted role. Readiness, anonymous session rejection, Secure/HttpOnly/SameSite cookies and the public callback URL passed. HTTPS discovery used a stub. The production identity provider and tunnel have not been exercised.
- cloudflared 2026.12.2 validated config.yml and matched the API to loopback, actuator and unknown hosts to 404. systemd-analyze verified both unit definitions. No services were installed. The packaged application resources were checked for local credential values and source maps.
- JAR SHA-256 is f280790c0dcb5f916f9fca5cc6fa99b6990bedfa1d5b6fe923c1d1ee91893681. The local release log is .local/release-milestone.log.

Before live traffic, validate the real hostname, edge policies and sign-in, rehearse restores and rollback, test load and alerts, and complete product acceptance, security review and release approval. The single process loses sessions on restart.
