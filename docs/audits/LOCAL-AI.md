# Local AI execution

Local make verify-milestone passed 205 tests. Totals were 43 Java unit, 104 integration, 43 web and 15 packaged browser scenarios. Line coverage was 93.21% and branch coverage 76.19%. The isolated AgentIT checks cover access, stale approvals, scheduling, suppression, memory isolation, model failures and six workflow paths. LocalModelTest covers malformed output, unexpected fields, links, length limits and token accounting.

In a separate run against the local development server, both extended browser scenarios passed with CRM_LOCAL_AI_TEST=yes. The Studio project and Email follow-ups scenarios exercised all six agents with qwen2.5:7b on synthetic inputs, approved edited text, rejected a voice draft, verified an unsent email with no To header, checked the voice download for RIFF and size, scheduled and cancelled a job, and opened private history. Tests did not evaluate business accuracy, real-time calls, Gmail delivery, or uninterrupted service after restart.

Reproduce the optional browser run with the normal local test environment, local Ollama model and FFmpeg with Flite. From apps/web run CRM_LOCAL_AI_TEST=yes npx --no-install playwright test -g 'Studio project|Email follow-ups'. Respect the session request limit. Finish this run before rebuilding the API jar.

## Non-voice recheck

Both local browser scenarios passed with `CRM_LOCAL_AI_TEST=yes CRM_SKIP_VOICE_TEST=yes`. Enquiry, Email, Proposal, Project Manager and Handover each completed generation with the local Qwen model on synthetic records and saved a human-edited approval. The Enquiry case also scheduled and cancelled a job. The Email case excluded a do-not-contact lead and verified that the unsent export has no To header. Integration tests used a simulated Gmail provider for OAuth, approval, opt-outs and duplicate prevention. No live mailbox was connected or used.

The deal agents now consume bounded, redacted deal details, client requirements and delivery team from deals created without customer links. The API integration test validates these inputs for all three deal agents. Gmail rechecks the mailbox credential just before committing the send reservation. The drafting worker categorizes malformed model JSON as invalid output. Voice generation and live streaming were excluded from the real-model check.

A production deployment still requires a staging model capacity check, separate Gmail OAuth setup if sending is needed, and a controlled delivery test. Follow the [deployment guide](../../infra/deploy/README.md).

Release verification passed 49 Java unit checks, 171 integration checks, 69 web unit checks and all 20 browser checks. Coverage was 92.25% line and 77.70% branch. Static analysis and the available-history and dependency scans passed. The production-profile smoke test applied V26 with verified PostgreSQL TLS, checked readiness and cookies, and verified the CRM-to-Keycloak-to-Google sign-in redirect using a synthetic client. These runs did not deploy the CRM or complete a live Google consent or Gmail delivery flow.
