-- The application cannot create objects or modify Flyway history.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE FUNCTION actor_id() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('crm.actor', true),'')::uuid $$;
CREATE FUNCTION workspace_id() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('crm.tenant', true),'')::uuid $$;

GRANT EXECUTE ON FUNCTION actor_id(), workspace_id() TO crm_app;
CREATE TABLE identities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  issuer text NOT NULL,
  subject text NOT NULL,
  UNIQUE (issuer,subject)
);
ALTER TABLE identities ENABLE ROW LEVEL SECURITY;
ALTER TABLE identities FORCE ROW LEVEL SECURITY;
CREATE POLICY self ON identities USING (
  issuer = current_setting('crm.issuer',true) AND subject = current_setting('crm.subject',true)
);
GRANT SELECT, INSERT ON identities TO crm_app;

CREATE TABLE workspaces (
  tenant_id uuid PRIMARY KEY,
  name varchar(80) NOT NULL CHECK (length(trim(name)) > 0),
  creator uuid NOT NULL REFERENCES identities,
  creation_key uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  version bigint NOT NULL DEFAULT 1,
  UNIQUE (creator,creation_key)
);
CREATE TABLE members (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid REFERENCES identities,
  email varchar(254) NOT NULL,
  role text NOT NULL CHECK (role IN ('OWNER','ADMIN','MANAGER','REP','DELIVERY','READ_ONLY')),
  status text NOT NULL CHECK (status IN ('INVITED','ACTIVE','REVOKED')),
  expires_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  version bigint NOT NULL DEFAULT 1,
  PRIMARY KEY(tenant_id,id),
  CHECK (status <> 'ACTIVE' OR actor IS NOT NULL),
  CHECK (status <> 'INVITED' OR (actor IS NULL AND expires_at IS NOT NULL AND role <> 'OWNER'))
);
CREATE UNIQUE INDEX current_email ON members(tenant_id,email) WHERE status <> 'REVOKED';
CREATE UNIQUE INDEX current_member ON members(actor,tenant_id) WHERE status = 'ACTIVE';
CREATE INDEX member_search ON members(tenant_id,email text_pattern_ops);
ALTER TABLE members ENABLE ROW LEVEL SECURITY;
ALTER TABLE members FORCE ROW LEVEL SECURITY;
CREATE POLICY own_memberships ON members FOR SELECT USING (workspace_id() IS NULL AND actor=actor_id() AND status='ACTIVE');
CREATE POLICY scoped ON members USING (tenant_id=workspace_id() AND actor_id() IS NOT NULL);
ALTER TABLE workspaces ENABLE ROW LEVEL SECURITY;
ALTER TABLE workspaces FORCE ROW LEVEL SECURITY;
CREATE POLICY discovery ON workspaces FOR SELECT USING (
  EXISTS (SELECT 1 FROM members m WHERE m.tenant_id=workspaces.tenant_id
          AND m.actor=actor_id() AND m.status='ACTIVE')
);
CREATE POLICY provision ON workspaces FOR INSERT WITH CHECK (tenant_id=workspace_id() AND creator=actor_id());
GRANT SELECT, INSERT ON workspaces, members TO crm_app;
GRANT UPDATE(actor,status,version) ON members TO crm_app;

CREATE TABLE audit_log (
  tenant_id uuid NOT NULL,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid NOT NULL REFERENCES identities,
  operation text NOT NULL,
  member_id uuid NOT NULL,
  changed_fields text[] NOT NULL,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,member_id) REFERENCES members(tenant_id,id)
);
CREATE INDEX audit_time ON audit_log(tenant_id,created_at,id);
CREATE TABLE receipts (
  tenant_id uuid NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  operation text NOT NULL,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL,
  member_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id,actor,operation,request_key),
  FOREIGN KEY (tenant_id,member_id) REFERENCES members(tenant_id,id)
);
ALTER TABLE audit_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_log FORCE ROW LEVEL SECURITY;
CREATE POLICY scoped ON audit_log USING (tenant_id=workspace_id() AND actor=actor_id());
ALTER TABLE receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE receipts FORCE ROW LEVEL SECURITY;
CREATE POLICY scoped ON receipts USING (tenant_id=workspace_id() AND actor=actor_id());
GRANT INSERT ON audit_log TO crm_app;
GRANT SELECT, INSERT ON receipts TO crm_app;
