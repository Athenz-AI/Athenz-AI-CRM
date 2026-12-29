# Enable Google sign-in for ATHENZ CRM

The CRM sends users to Keycloak, which brokers Google sign-in. Keycloak remains the issuer for the CRM. The existing work account login remains available. The Google button is off by default.

## Configure the provider

1. In the target Keycloak realm, add the Google identity provider with alias `google`. Copy the **Redirect URI** shown by Keycloak. For the local realm it is `http://localhost:8180/realms/crm/broker/google/endpoint`. For an HTTPS issuer such as `https://id.example.com/realms/crm`, it is `https://id.example.com/realms/crm/broker/google/endpoint`.
2. In [Google Cloud](https://console.cloud.google.com/auth/clients), configure the OAuth audience and branding. Choose Internal for an eligible organization-only deployment, or restrict testing to explicitly approved accounts. Create a Web application OAuth client for this environment and register the exact URI from step 1. Follow [Google's redirect URI requirements](https://developers.google.com/identity/protocols/oauth2/web-server#uri-validation). Keep the existing CRM callback `APP_ORIGIN/login/oauth2/code/keycloak` on the Keycloak client.
3. Enter the Google client ID and client secret in Keycloak using the administrative console or a protected deployment process. Do not place the Google secret in the frontend, CRM environment, repository, tickets or chat. Leave the CRM's OIDC_SECRET unchanged.
4. Use scopes `openid email profile`. Disable token storage. Enable Hide on Login Page so only the CRM shortcut initiates the Google flow. Require the Google ID token claim `email_verified` to match `^true$` using the claim filter. With that filter in place, enable Trust Email for Google and set Sync Mode to Force so existing accounts refresh on sign-in. Keep proof of account ownership when linking existing users. Configure verification mail if the realm requires it. Restrict first login to the approved audience before opening access. Disabling self-registration alone is insufficient to enforce an invitation-only broker policy. See [Keycloak identity brokering](https://www.keycloak.org/docs/latest/server_admin/index.html#_identity_broker).
5. Save and enable the provider. For a new realm, the companion google.json is a provider template for the identityProviders array. Supply its placeholders using protected Keycloak environment configuration during import. Existing realms need admin configuration. Do not delete or reimport a working realm.
6. Set `CRM_GOOGLE_LOGIN=true` in the **CRM API** runtime environment and restart the API. For the systemd deployment this setting belongs in /etc/athenz/runtime.env. For a configured local realm, set `CRM_GOOGLE_LOGIN=true` in the ignored .env file and restart with `make dev`. An explicit shell setting takes precedence. Store only the flag there, never the Google secret. No browser rebuild is required to change this flag.

## Verify and disable

In a private browser session, open the CRM and choose **Continue with Google**. Verify the consent screen, the returned identity and the exact authorized workspaces. Test cancellation, account collisions, forbidden accounts, unverified email, logout and the standard login. A CRM logout ends the CRM session. Google and Keycloak may retain their own sessions.

To remove the shortcut, unset CRM_GOOGLE_LOGIN and restart the API. Disable the Google provider in Keycloak to stop broker logins. Existing sessions follow their own expiry and revocation policy.

The local release check uses synthetic credentials and intercepts the Google request in Chromium. It verifies redirect construction only. Consent, Google token exchange, first-login policy and account linking require a configured staging client.
