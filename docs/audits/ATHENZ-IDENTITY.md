# ATHENZ identity review

The light workspace uses the [Brand Hub](https://athenz-brand-hub.ps-tech-solu-0127.chatgpt.site/) referenced by the [Brand Tools manifest](https://athenz-brand-tools.ps-tech-solu-0127.chatgpt.site/manifest.json). The private MCP endpoint required authentication. Official assets came from the public hub. The app makes no runtime requests to either service.

## Review

- Chromium exercised both authentication pages at 1280, 390 and 320 pixels, then checked Leads, Accounts, Contacts, Deals, Pipelines and Settings at 1098, 390 and 320 pixels using local synthetic data. No page-level horizontal overflow was observed.
- axe reported no violations on the sampled authentication and workspace views at desktop and 390px. These checks do not cover every possible dialog, data combination, browser or assistive device.
- Review of a workspace with over 100 memberships exposed a persistent workspace list on mobile. The mobile disclosure now opens the list on demand and closes it on selection. A regression test covers opening, selecting and closing.
- Review of the open lead form found a low-contrast hover label. The final hover state rendered white text on #292929. The focused axe check on that form reported no violations.
- The login theme must also be installed in the target Keycloak environment. Local login, session creation and logout used real OIDC with synthetic identities. No remote deployment took place.

The final local `make release` passed all 189 cases (42 unit, 99 integration, 36 web and 12 Chromium), the six-width lead regression and the V15 production smoke test. Log stored locally at .local/identity-final.log.

## Account menu

The header avatar was a static span. It now opens an account popover with the authenticated email, current workspace, role, settings and sign-out. Both sign-out controls share the same CSRF-protected logout operation and clear the query cache on success. The sidebar remains available without an active workspace.

The Playwright account menu regression checks mouse and keyboard activation, Escape, outside dismissal, settings navigation, mobile placement below the avatar, and a 401 session response after sign-out. Additional Chromium checks at 1098 and 390 pixels used a synthetic account and found no axe violations with the menu open.
