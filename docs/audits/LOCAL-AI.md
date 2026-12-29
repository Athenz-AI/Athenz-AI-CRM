# Local AI execution

Local make verify-milestone passed 205 tests. Totals were 43 Java unit, 104 integration, 43 web and 15 packaged browser scenarios. Line coverage was 93.21% and branch coverage 76.19%. The isolated AgentIT checks cover access, stale approvals, scheduling, suppression, memory isolation, model failures and six workflow paths. LocalModelTest covers malformed output, unexpected fields, links, length limits and token accounting.

In a separate run against the local development server, both extended browser scenarios passed with CRM_LOCAL_AI_TEST=yes. The Studio project and Email follow-ups scenarios exercised all six agents with qwen2.5:7b on synthetic inputs, approved edited text, rejected a voice draft, verified an unsent email with no To header, checked the voice download for RIFF and size, scheduled and cancelled a job, and opened private history. Tests did not evaluate business accuracy, real-time calls, Gmail delivery, or uninterrupted service after restart.

Reproduce the optional browser run with the normal local test environment, local Ollama model and FFmpeg with Flite. From apps/web run CRM_LOCAL_AI_TEST=yes npx --no-install playwright test -g 'Studio project|Email follow-ups'. Respect the session request limit. Finish this run before rebuilding the API jar.
