ALTER TABLE leads ADD COLUMN qualified_at timestamptz;
GRANT UPDATE (qualified_at) ON leads TO crm_app;

CREATE TABLE deals (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  owner_id uuid,
  created_by uuid NOT NULL REFERENCES identities,
  title varchar(160) NOT NULL CHECK (btrim(title) <> ''),
  account_id uuid NOT NULL,
  contact_id uuid NOT NULL,
  pipeline_id uuid NOT NULL,
  pipeline_version bigint NOT NULL,
  stage_id uuid NOT NULL,
  version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  archived_at timestamptz,
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,owner_id) REFERENCES members (tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts (tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts (tenant_id,id),
  FOREIGN KEY (tenant_id,pipeline_id,pipeline_version,stage_id)
    REFERENCES pipeline_stages (tenant_id,pipeline_id,version,id)
);
CREATE INDEX deal_owner_index ON deals (tenant_id,owner_id,created_at DESC,id DESC);
CREATE INDEX deal_stage_index ON deals (tenant_id,pipeline_id,stage_id,created_at DESC,id DESC);
CREATE INDEX deal_account_index ON deals (tenant_id,account_id);
CREATE INDEX deal_contact_index ON deals (tenant_id,contact_id);

ALTER TABLE deals ENABLE ROW LEVEL SECURITY;
ALTER TABLE deals FORCE ROW LEVEL SECURITY;
CREATE POLICY deal_read ON deals FOR SELECT TO crm_app
  USING (tenant_id = workspace_id() AND (
    lead_role() IN ('OWNER','ADMIN') OR (
      lead_role() IN ('MANAGER','REP') AND (
        owner_id = (SELECT id FROM members WHERE tenant_id = workspace_id() AND actor = actor_id() AND status = 'ACTIVE')
        OR sales_granted('deals',id,owner_id)
      )
    )
  ));
CREATE POLICY deal_create ON deals FOR INSERT TO crm_app
  WITH CHECK (
    tenant_id = workspace_id() AND created_by = actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
    AND owner_id = (SELECT id FROM members WHERE tenant_id = workspace_id() AND actor = actor_id() AND status = 'ACTIVE')
    AND EXISTS (SELECT FROM accounts a WHERE a.tenant_id = deals.tenant_id AND a.id = deals.account_id
                AND a.archived_at IS NULL)
    AND EXISTS (SELECT FROM contacts c WHERE c.tenant_id = deals.tenant_id AND c.id = deals.contact_id
                AND c.account_id = deals.account_id AND c.archived_at IS NULL)
    AND EXISTS (
      SELECT FROM pipelines p JOIN pipeline_stages s
        ON s.tenant_id = p.tenant_id AND s.pipeline_id = p.id AND s.version = p.version
      WHERE p.tenant_id = deals.tenant_id AND p.id = deals.pipeline_id AND p.version = deals.pipeline_version
        AND s.id = deals.stage_id AND s.position = 1 AND s.outcome = 'OPEN'
    )
  );
GRANT SELECT, INSERT (tenant_id,owner_id,created_by,title,account_id,contact_id,pipeline_id,pipeline_version,stage_id)
  ON deals TO crm_app;

CREATE TABLE lead_conversions (
  tenant_id uuid NOT NULL,
  lead_id uuid NOT NULL,
  account_id uuid NOT NULL,
  contact_id uuid NOT NULL,
  deal_id uuid NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint) = 32),
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,lead_id),
  UNIQUE (tenant_id,actor,request_key),
  UNIQUE (tenant_id,deal_id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads (tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts (tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts (tenant_id,id),
  FOREIGN KEY (tenant_id,deal_id) REFERENCES deals (tenant_id,id)
);
ALTER TABLE lead_conversions ENABLE ROW LEVEL SECURITY;
ALTER TABLE lead_conversions FORCE ROW LEVEL SECURITY;
CREATE POLICY conversion_read ON lead_conversions FOR SELECT TO crm_app
  USING (tenant_id = workspace_id() AND EXISTS (
    SELECT FROM leads l WHERE l.tenant_id = lead_conversions.tenant_id AND l.id = lead_conversions.lead_id
  ));
CREATE POLICY conversion_system_read ON lead_conversions FOR SELECT TO crm_migrator
  USING (tenant_id = workspace_id());
CREATE POLICY conversion_create ON lead_conversions FOR INSERT TO crm_app
  WITH CHECK (
    tenant_id = workspace_id() AND actor = actor_id()
    AND EXISTS (
      SELECT FROM leads l WHERE l.tenant_id = lead_conversions.tenant_id AND l.id = lead_conversions.lead_id
        AND l.qualified_at IS NOT NULL AND l.merged_at IS NULL AND l.archived_at IS NULL
    )
    AND EXISTS (
      SELECT FROM deals d WHERE d.tenant_id = lead_conversions.tenant_id AND d.id = lead_conversions.deal_id
        AND d.created_by = actor_id() AND d.account_id = lead_conversions.account_id
        AND d.contact_id = lead_conversions.contact_id AND d.archived_at IS NULL
    )
  );
GRANT SELECT, INSERT (tenant_id,lead_id,account_id,contact_id,deal_id,actor,request_key,fingerprint,request_id)
  ON lead_conversions TO crm_app;

CREATE TABLE lead_qualification_audit (
  tenant_id uuid NOT NULL,
  lead_id uuid NOT NULL,
  version bigint NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  qualified_at timestamptz NOT NULL,
  PRIMARY KEY (tenant_id,lead_id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads (tenant_id,id)
);
ALTER TABLE lead_qualification_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE lead_qualification_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY qualification_audit_append ON lead_qualification_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id = workspace_id() AND actor = actor_id());

CREATE FUNCTION record_qualification() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF OLD.qualified_at IS NOT NULL OR NEW.qualified_at IS NULL
     OR OLD.archived_at IS NOT NULL OR OLD.merged_at IS NOT NULL
     OR NEW.archived_at IS NOT NULL OR NEW.merged_at IS NOT NULL
     OR NEW.version <> OLD.version + 1 THEN
    RAISE EXCEPTION 'Invalid qualification transition' USING ERRCODE = '23514';
  END IF;
  INSERT INTO public.lead_qualification_audit (tenant_id,lead_id,version,actor,request_id,qualified_at)
    VALUES (NEW.tenant_id,NEW.id,NEW.version,public.actor_id(),
            nullif(current_setting('crm.request',true),'')::uuid,NEW.qualified_at);
  RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION record_qualification() FROM PUBLIC;
CREATE TRIGGER lead_qualification_event AFTER UPDATE OF qualified_at ON leads
  FOR EACH ROW WHEN (OLD.qualified_at IS DISTINCT FROM NEW.qualified_at) EXECUTE FUNCTION record_qualification();

CREATE FUNCTION preserve_converted_lead() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended(NEW.tenant_id::text,0));
  IF EXISTS (
    SELECT FROM public.lead_conversions WHERE tenant_id = NEW.tenant_id AND lead_id = NEW.source_id
  ) THEN
    RAISE EXCEPTION 'Converted lead must remain canonical' USING ERRCODE = '23505';
  END IF;
  RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION preserve_converted_lead() FROM PUBLIC;
CREATE TRIGGER conversion_preserve_canonical BEFORE INSERT ON lead_merges
  FOR EACH ROW EXECUTE FUNCTION preserve_converted_lead();

CREATE FUNCTION require_conversion_receipt() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF NOT EXISTS (
    SELECT FROM public.lead_conversions WHERE tenant_id = NEW.tenant_id AND deal_id = NEW.id
  ) THEN
    RAISE EXCEPTION 'Deal conversion requires a receipt' USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION require_conversion_receipt() FROM PUBLIC;
CREATE CONSTRAINT TRIGGER deal_requires_conversion AFTER INSERT ON deals
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_conversion_receipt();
