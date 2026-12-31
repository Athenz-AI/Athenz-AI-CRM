# Render and Cloudflare staging

This setup is for synthetic CRM data and a short Gmail delivery test. Render runs separate Free web services for Spring Boot and Keycloak. Use one Free PostgreSQL instance in their region, with a separate Keycloak database or schema and role. The staging database expires after 30 days. Both services share the workspace's monthly free instance hours and sleep after inactivity. Keep the workspace on the Free plan and check its included usage before allocating anything. See [Render free limits](https://render.com/docs/free).

## Render origin

1. In the Render Dashboard create a Free Docker web service with the repository root as build context and `infra/render/Dockerfile` as the Dockerfile. Use `/healthz` for the health check. The app and management endpoints listen on container loopback. The edge proxy binds the Render port.
2. Configure a dedicated CRM database, use `infra/docker/roles.sql` with independently generated passwords, and run the packaged JAR with `--migrate` from an authorized administration machine. Give the running service the `crm_app` credentials only. Verify the Render PostgreSQL external hostname with `sslmode=verify-full` and a trusted CA bundle. Render's internal database endpoint uses a self-signed certificate, so it cannot satisfy the application's verified-TLS policy. Restrict external database access to the required Render outbound ranges and the operator for migrations. See [Render database connections](https://render.com/docs/postgresql-creating-connecting).
3. Configure staging Keycloak with a separate database role and a verified-email realm limited to approved test identities. The Keycloak confidential client uses `https://athenzcrm.pages.dev/login/oauth2/code/keycloak`. Set `OIDC_ISSUER` to its public HTTPS realm URL.
4. Configure the Render service with `APP_ORIGIN=https://athenzcrm.pages.dev`, `OIDC_ISSUER`, `OIDC_SECRET`, `DB_URL`, `DB_PASSWORD` and the approved staging creator in `CRM_WORKSPACE_CREATORS`. Generate a 32-byte hex `CRM_EDGE_TOKEN` and configure it as a secret in both Render and Pages. Requests reaching the Render service directly get HTTP 403 except its health endpoint. Keep the voice flag disabled.

## Cloudflare Pages

Build the frontend, copy the contents of `apps/web/dist/` into a separate staging upload directory, then add only `infra/pages/_worker.js`, `infra/pages/_routes.json` and `infra/pages/_headers` from the deployment configuration. Set `CRM_RENDER_ORIGIN` to the verified Render HTTPS origin and configure the shared edge secret before deploying to the Pages project. The Worker forwards the CRM and OAuth routes while serving the static UI directly. Verify that anonymous `/v1/session` returns 401, an OAuth redirect keeps its headers and that the browser receives the session cookie under the Pages hostname. Run `node --test infra/pages/proxy.test.mjs` before deploying changes.

## Gmail pilot

Enable the Gmail API in a dedicated Google Cloud OAuth test project or client. Authorize the designated sender as a test user. Register `https://athenzcrm.pages.dev/v1/gmail/callback` on the Gmail web client. This is separate from any Keycloak Google sign-in callback. Set `CRM_GMAIL_ENABLED=true`, `CRM_GMAIL_ID`, `CRM_GMAIL_SECRET`, `CRM_GMAIL_SENDER` and `CRM_GMAIL_KEY` in the Render environment, with a separate 32-byte hex encryption key. External Google apps in Testing normally receive seven-day refresh tokens for Gmail access.

Sign in as the configured sender, connect Gmail and verify the UI shows the connected mailbox. Use a synthetic lead with an opt-in, a due follow-up and a distinct inbox explicitly authorized to receive one message. Prepare an approved staging-only email draft. The Render Free web service does not have resources provisioned for Ollama, so a draft fixture or separately provisioned staging model is needed for this step. Use the CRM's explicit send approval. Verify one provider acceptance, a matching Sent entry and receipt in the controlled inbox. If submission is uncertain, reconcile Sent before any retry.

## Local verification

The image builds from the repository and boots under a local 512 MiB memory cap with synthetic TLS PostgreSQL and an OIDC discovery stub. The origin smoke test checked readiness, rejected direct calls without the edge secret, returned 401 for a proxied anonymous API request, kept actuator endpoints private, and served the packaged frontend. The four Pages proxy tests passed. Render cold starts, live OAuth consent and receipt of a Gmail message remain to be tested on staging.
