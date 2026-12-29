# Optional Google login

Local make release passed 42 Java unit, 99 integration, 37 frontend and 12 Chromium tests, plus the production smoke check and scripts/google-smoke.sh. The latter runs an isolated Keycloak instance with a synthetic Google provider. Chromium verified the Google button, provider hint, S256 challenge, state, nonce and broker callback. Requests outside the two local origins were intercepted. The ordinary path and unknown provider query did not forward an identity provider hint. Packaged tests verified disabled behavior.

The automated release suite uses no live Google account or client. See infra/identity/README.md for staging checks. The button image comes from https://developers.google.com/identity/images/g-logo.png.

## Local activation

The local realm was backed up before provisioning. The client matched the registered localhost broker callback. The temporary setup service was removed, and a new token request with its credentials failed as expected. A separate browser check verified the enabled button and the live authorization endpoint returned the Google sign-in page. Account consent, token exchange and account linking still require an interactive Google login. Production configuration was unchanged.

## Recovery after a denied session

An existing Google-linked identity had an email but its verified flag was false. The prior provider configuration disabled email trust and imported only once. The local Google provider and template now require a true email_verified claim, trust that claim and refresh on subsequent broker logins. No account was manually marked verified. The CRM still rejects unverified sessions.

An isolated check with the installed Keycloak 26.8.4 Google provider rejected absent and false claims and refreshed a synthetic unverified identity on a true claim. The browser now presents fresh login links on session denial. The Google shortcut requests fresh authentication. A real user must sign in again to obtain new claims.

The recovery release run passed 42 Java unit, 99 integration, 38 frontend and 12 Chromium tests, plus both smoke checks.
