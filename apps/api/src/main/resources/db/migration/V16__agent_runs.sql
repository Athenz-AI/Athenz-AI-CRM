CREATE TABLE agent_runs (
 tenant_id uuid NOT NULL REFERENCES workspaces,
 actor uuid NOT NULL DEFAULT actor_id() REFERENCES identities,
 id uuid NOT NULL DEFAULT gen_random_uuid(),
 request_key uuid NOT NULL,
 mode text NOT NULL CHECK (mode IN ('ENQUIRY','EMAIL','VOICE','PROPOSAL','PROJECT','HANDOVER')),
 lead_id uuid, deal_id uuid,
 record_version bigint NOT NULL CHECK (record_version>0),
 delay_minutes integer NOT NULL CHECK (delay_minutes BETWEEN 0 AND 10080),
 created_at timestamptz NOT NULL DEFAULT now(),
 due_at timestamptz NOT NULL,
 started_at timestamptz,
 finished_at timestamptz,
 reviewed_at timestamptz,
 status text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','RUNNING','REVIEW','APPROVED','REJECTED','FAILED','CANCELLED')),
 model text NOT NULL,
 draft text NOT NULL DEFAULT '' CHECK (length(draft)<=3000),
 revision text NOT NULL DEFAULT '' CHECK (length(revision)<=3000),
 tokens integer NOT NULL DEFAULT 0 CHECK (tokens>=0),
 PRIMARY KEY(tenant_id,actor,id),
 UNIQUE(tenant_id,actor,request_key),
 FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
 FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id),
 CHECK (num_nonnulls(lead_id,deal_id)=1 AND (lead_id IS NOT NULL)=(mode IN ('ENQUIRY','EMAIL','VOICE')))
);
CREATE INDEX agent_history ON agent_runs(tenant_id,actor,mode,coalesce(lead_id,deal_id),created_at DESC);
CREATE UNIQUE INDEX agent_active ON agent_runs(tenant_id,actor,mode,coalesce(lead_id,deal_id)) WHERE status IN ('QUEUED','RUNNING');
ALTER TABLE agent_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_runs FORCE ROW LEVEL SECURITY;
CREATE POLICY agent_private ON agent_runs TO crm_app USING (
 tenant_id=workspace_id() AND actor=actor_id() AND
 field_record_visible(CASE WHEN lead_id IS NULL THEN 'deals' ELSE 'leads' END, coalesce(lead_id,deal_id),false)
);
GRANT SELECT, INSERT ON agent_runs TO crm_app;
GRANT UPDATE(status,started_at,finished_at,reviewed_at,draft,revision,tokens) ON agent_runs TO crm_app;
