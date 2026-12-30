# Staging operations

Keep one Linux host and plain scripts. The first release serves about eight people, so a container platform and a separate monitoring stack would add more to run than they protect.

- **Signed releases.** An operator signs the checksum list offline. The host holds the public key only and refuses anything else.
- **Forward-only schema.** Each release records its schema and the oldest code that schema supports. Rollback is automatic when a new release is unhealthy and refused when the schema is too new.
- **One-time codes for everyone.** Roles live in the CRM, so Keycloak cannot tell an owner from a representative. A copied login flow makes the code mandatory, including after brokered sign-in.
- **Identity as reviewed code.** `identity.py` applies and checks the realm, so console drift is visible.
- **Separate management port.** Health and metrics listen on a second loopback port that the tunnel never routes.
- **Small monitor.** One script checks eleven conditions and calls one alert command. It needs an outside heartbeat to cover the loss of the host.
- **Security scan inside `make release`.** Secrets, known vulnerabilities in shipped packages and static analysis all fail the build. Exclusions are listed per class with a reason.

Signing in CI and scanning full history in CI need changes to the workflow file. The current GitHub login lacks the `workflow` scope, so they are pending.

Revisit this when the CRM needs a second instance, zero-downtime releases or an availability commitment.
