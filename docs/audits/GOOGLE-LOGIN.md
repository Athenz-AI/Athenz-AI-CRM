# Optional Google login

Local make release passed 42 Java unit, 99 integration, 37 frontend and 12 Chromium tests, plus the production smoke check and scripts/google-smoke.sh. The latter runs an isolated Keycloak instance with a synthetic Google provider. Chromium verified the Google button, provider hint, S256 challenge, state, nonce and broker callback. Requests outside the two local origins were intercepted. The ordinary path and unknown provider query did not forward an identity provider hint. Packaged tests verified disabled behavior.

No Google account, live client, consent, account linking or Google token exchange was tested. See infra/identity/README.md for staging checks. The button image comes from https://developers.google.com/identity/images/g-logo.png.
