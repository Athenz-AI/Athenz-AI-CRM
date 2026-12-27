CREATE FUNCTION lead_role() RETURNS text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT role FROM public.members WHERE tenant_id=public.workspace_id()
    AND actor=public.actor_id() AND status='ACTIVE'
$$;
REVOKE ALL ON FUNCTION lead_role() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION lead_role() TO crm_app;

CREATE TABLE leads (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  owner_id uuid NOT NULL,
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  name varchar(120) NOT NULL CHECK (length(btrim(name))>0),
  company varchar(160) NOT NULL DEFAULT '',
  company_key text NOT NULL DEFAULT '',
  email varchar(254) NOT NULL DEFAULT '',
  email_key varchar(254) NOT NULL DEFAULT '',
  phone varchar(40) NOT NULL DEFAULT '',
  phone_key varchar(16) NOT NULL DEFAULT '',
  domain varchar(254) NOT NULL DEFAULT '',
  domain_key varchar(253) NOT NULL DEFAULT '',
  source text NOT NULL CHECK (source IN ('REFERRAL','WEBSITE','EVENT','OUTBOUND','OTHER')),
  channel text NOT NULL CHECK (channel IN ('EMAIL','PHONE','WEB','IN_PERSON','OTHER')),
  provenance varchar(500) NOT NULL CHECK (length(btrim(provenance))>0),
  permission_basis text NOT NULL CHECK (permission_basis IN
    ('UNKNOWN','CONSENT_RECORDED','OTHER_BASIS_RECORDED','DO_NOT_CONTACT')),
  verification text NOT NULL DEFAULT 'UNVERIFIED' CHECK (verification='UNVERIFIED'),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,owner_id) REFERENCES members(tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key)
);
CREATE INDEX leads_order ON leads(tenant_id,created_at DESC,id DESC);
CREATE INDEX leads_email ON leads(tenant_id,email_key) WHERE email_key<>'';
CREATE INDEX leads_phone ON leads(tenant_id,phone_key) WHERE phone_key<>'';
CREATE INDEX leads_domain ON leads(tenant_id,domain_key) WHERE domain_key<>'';
CREATE INDEX leads_company ON leads(tenant_id,company_key) WHERE company_key<>'';

ALTER TABLE leads ENABLE ROW LEVEL SECURITY;
ALTER TABLE leads FORCE ROW LEVEL SECURITY;
CREATE POLICY lead_read ON leads FOR SELECT TO crm_app USING (
  tenant_id=workspace_id() AND (
    (SELECT lead_role()) IN ('OWNER','ADMIN') OR (
      (SELECT lead_role()) IN ('MANAGER','REP') AND owner_id IN (
        SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE'
      )
    )
  )
);
CREATE POLICY lead_create ON leads FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND created_by=actor_id() AND
  (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP') AND owner_id IN (
    SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE'
  )
);
GRANT SELECT, INSERT ON leads TO crm_app;

CREATE TABLE lead_audit (
  tenant_id uuid NOT NULL,
  lead_id uuid NOT NULL,
  operation text NOT NULL CHECK (operation='lead.created'),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,lead_id,operation),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id)
);
ALTER TABLE lead_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE lead_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY lead_audit_append ON lead_audit FOR INSERT TO crm_migrator WITH CHECK (
  tenant_id=workspace_id() AND actor=actor_id()
);
CREATE FUNCTION record_lead_creation() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  INSERT INTO public.lead_audit(tenant_id,lead_id,operation,actor,request_id)
  VALUES (NEW.tenant_id,NEW.id,'lead.created',NEW.created_by,
          nullif(current_setting('crm.request',true),'')::uuid);
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION record_lead_creation() FROM PUBLIC;
CREATE TRIGGER lead_created AFTER INSERT ON leads FOR EACH ROW EXECUTE FUNCTION record_lead_creation();
