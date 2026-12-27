# 0001 · Modular Spring service with a same-origin React client

Accepted for local implementation by engineering on 2026-12-27. Founder sign-off and hosting selection pending.

A lean team needs one transaction for permission checks, reference integrity, idempotency and audit. Use Java 21 and Spring Boot 4.2.1 with the Boot dependency BOM, Spring Security OIDC, validation, JdbcClient and Flyway. The [Boot 4.2 requirements](https://docs.spring.io/spring-boot/system-requirements.html) cover Java 21 and Maven 3.10.0. The Maven wrapper distribution is checksum pinned. Use explicit SQL for transaction settings, advisory locks and conditional membership changes. Add Spring Data JPA with the first ordinary sales aggregates. Boot's test starter supplies Jupiter on the supported platform. ArchUnit checks package cycles.

Use [PostgreSQL 18 row policies](https://www.postgresql.org/docs/18/ddl-rowsecurity.html) alongside service checks. Integration tests create a disposable database inside the digest-pinned Compose cluster to reuse the exact startup grants. This replaces Testcontainers for M0 and requires a working local Docker daemon and identity discovery. A fresh checkout run needs a new volume and independent credentials.

The authenticated application has no public rendering need. React 19.3.1 with [Vite](https://vite.dev/guide/), strict TypeScript, CSS, Zod and TanStack Query keeps server logic in Spring. Vite proxies the local login, logout and API paths preserving Host. Production needs a TLS gateway serving SPA and API from one origin. Local session memory is intentionally single-instance. Select shared revocable sessions or a tested affinity and failover design before horizontal scaling.

Use [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html) and an HttpOnly session. A confidential OIDC client keeps provider tokens on the server. Pin the issuer and callback. Browser tenant IDs are resource selectors. User identity derives from issuer and subject. Verified email is only the invitation binding. Never associate an existing membership by matching email after a subject change.

No paid infrastructure, provider, pricing, billing policy or SLA was approved by this decision.
