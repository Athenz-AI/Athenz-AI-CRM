# 0007 · Broker Google authentication through Keycloak

Use the existing confidential Keycloak registration, issuer, session, callback, CSRF protection and verified-email checks. The explicit Google shortcut adds an allowlisted provider hint and S256 PKCE on the Spring-to-Keycloak leg. User-supplied provider URLs and redirect destinations are never forwarded. The Google client belongs to Keycloak.

The anonymous session response advertises the optional button via a non-secret header. This flag controls discovery and routing only. Keycloak controls provider access, account linking and identity verification. The CRM continues to authorize workspaces by its existing identity and membership checks. See the [setup guide](../../../infra/identity/README.md).
