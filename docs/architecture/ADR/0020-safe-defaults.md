# Safe defaults for the internal release

- **Feature switches.** AI drafting, live voice and Gmail are separate server settings, all off in the `prod` profile. The API returns 503 for a disabled action. The session tells the interface what is off so it can say so.
- **Strict transport.** The tunnel ends TLS and the application sees plain HTTP, so it sends `Strict-Transport-Security` itself in production.
- **Sign-in limits.** Each address gets 60 sign-in or signed-out API requests a minute. The address comes from `CF-Connecting-IP` only when the connection is from loopback, so a direct client cannot forge it. IPv6 addresses share a limit per /64. Counts live in memory and reset on restart, which fits a single process. Signed-in sessions keep their own limit.
- **Workspace creation.** Only addresses in `CRM_WORKSPACE_CREATORS` may create a workspace. The production default is nobody. Invited members are unaffected.
- **Time zones.** Each workspace has an IANA time zone, `Asia/Kolkata` by default. Owners and admins can change it, with a version check and audit row. "Today" follows it on the server and in the interface.
