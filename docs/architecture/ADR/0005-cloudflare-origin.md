# 0005 · Same-origin CRM behind Cloudflare Tunnel

Use one Java 21 artifact for the React application, Spring API and OIDC callback. This keeps the existing session and CSRF model, avoids cross-origin cookie sharing and exercises the packaged UI in the release gate. The production profile binds to loopback beside cloudflared. The connector owns public routing. The app constructs the login callback from the configured HTTPS origin and ignores forwarded headers.

A separate process applies existing Flyway migrations over verified TLS. The web process rejects migrator credentials and verifies the database role and row security on the pipeline table before startup. Only one instance is supported because sessions are local. Revisit session storage, HA and failover before horizontal scaling. See the [staging runbook](../../../infra/cloudflare/README.md).
