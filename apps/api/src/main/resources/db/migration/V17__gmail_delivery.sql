CREATE TABLE gmail_accounts (
 tenant_id uuid NOT NULL REFERENCES workspaces,
 actor uuid NOT NULL DEFAULT actor_id() REFERENCES identities,
 sender text NOT NULL, encrypted_token text NOT NULL, updated_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,actor)
);
ALTER TABLE gmail_accounts ENABLE ROW LEVEL SECURITY;
ALTER TABLE gmail_accounts FORCE ROW LEVEL SECURITY;
CREATE POLICY gmail_private ON gmail_accounts TO crm_app USING
 (tenant_id=workspace_id() AND actor=actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP'));
GRANT SELECT,INSERT,UPDATE,DELETE ON gmail_accounts TO crm_app;

CREATE TABLE gmail_delivery (
 tenant_id uuid NOT NULL, actor uuid NOT NULL DEFAULT actor_id(), run_id uuid NOT NULL,
 lead_id uuid NOT NULL, follow_up date NOT NULL, recipient text NOT NULL, sender text NOT NULL,
 evidence text NOT NULL CHECK(length(btrim(evidence)) BETWEEN 8 AND 300),
 state text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','ACCEPTED','REJECTED','UNKNOWN')),
 provider_id text NOT NULL DEFAULT '', submitted_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,actor,run_id),
 UNIQUE (tenant_id,lead_id,follow_up),
 FOREIGN KEY(tenant_id,actor,run_id) REFERENCES agent_runs(tenant_id,actor,id),
 FOREIGN KEY(tenant_id,lead_id) REFERENCES leads(tenant_id,id)
);
ALTER TABLE gmail_delivery ENABLE ROW LEVEL SECURITY;
ALTER TABLE gmail_delivery FORCE ROW LEVEL SECURITY;
CREATE POLICY delivery_private ON gmail_delivery TO crm_app USING (
 tenant_id=workspace_id() AND actor=actor_id() AND field_record_visible('leads',lead_id,false)
);
GRANT SELECT,INSERT ON gmail_delivery TO crm_app;
GRANT UPDATE(state,provider_id) ON gmail_delivery TO crm_app;
