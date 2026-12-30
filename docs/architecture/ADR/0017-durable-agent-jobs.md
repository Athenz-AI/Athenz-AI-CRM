# Durable agent jobs

This replaces the in-memory schedule from [ADR 0011](0011-local-agent-execution.md). `agent_runs` in PostgreSQL is the only queue. No message broker is needed for one process and a few jobs a minute.

- `claim_agent_run` takes one due job with `FOR UPDATE SKIP LOCKED`, counts the attempt and sets a random lease token with an expiry. It runs as `crm_migrator` because `crm_app` cannot see jobs across workspaces. It returns IDs and the actor's identity, never customer data.
- The claim commits before the model starts. No transaction stays open during generation.
- The worker then restores the actor's context and rechecks membership, record access, version, consent and opt-outs. It repeats those checks before storing the draft.
- Storing a draft requires the current token. A cancelled job or one taken over by another worker discards the late result.
- The lease is 180 seconds, longer than the 120-second model timeout. The worker polls every second, including at startup, so expired leases recover without anyone opening a page.
- Model and output failures retry after 30 and 60 seconds, up to three attempts. Lost access and changed records fail at once. `failure` stores a fixed code, never an exception message.

`crm.agents.worker=false` stops polling without disabling requests. Tests use it because cached Spring contexts share one database.

The worker runs one job at a time. A long job delays the others, so measure queue age before adding more workers.
