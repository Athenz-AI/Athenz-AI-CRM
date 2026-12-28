ALTER TABLE leads ADD COLUMN archived_at timestamptz;
ALTER TABLE leads ALTER COLUMN owner_id DROP NOT NULL;
ALTER TABLE leads ADD CONSTRAINT lead_retirement_exclusive CHECK (merged_at IS NULL OR archived_at IS NULL);

DROP POLICY lead_create ON leads;
CREATE POLICY lead_create ON leads FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND created_by=actor_id() AND
  ((owner_id IS NULL AND (SELECT lead_role()) IN ('OWNER','ADMIN')) OR (
    (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP') AND owner_id IN (
      SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE'
    )
  ))
);
CREATE POLICY lead_edit ON leads FOR UPDATE TO crm_app
  USING (tenant_id=workspace_id() AND merged_at IS NULL AND archived_at IS NULL AND (
    (SELECT lead_role()) IN ('OWNER','ADMIN') OR (
      (SELECT lead_role()) IN ('MANAGER','REP') AND owner_id IN (
        SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE'
      )
    )
  ))
  WITH CHECK (tenant_id=workspace_id() AND merged_at IS NULL);

-- Restrict inserts and updates to the intended lifecycle columns.
REVOKE INSERT ON leads FROM crm_app;
GRANT INSERT (tenant_id,owner_id,created_by,request_key,fingerprint,name,company,company_key,
              email,email_key,phone,phone_key,domain,domain_key,source,channel,provenance,permission_basis)
  ON leads TO crm_app;
GRANT UPDATE (name,company,company_key,email,email_key,phone,phone_key,domain,domain_key,archived_at,version)
  ON leads TO crm_app;

CREATE TABLE lead_lifecycle_audit (
  tenant_id uuid NOT NULL,
  lead_id uuid NOT NULL,
  version bigint NOT NULL CHECK (version>1),
  operation text NOT NULL CHECK (operation IN ('lead.edited','lead.archived')),
  changed_fields text[] NOT NULL CHECK (
    changed_fields <@ ARRAY['name','company','email','phone','domain','archivedAt']
  ),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,lead_id,version),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id)
);
ALTER TABLE lead_lifecycle_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE lead_lifecycle_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY lead_lifecycle_append ON lead_lifecycle_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());

CREATE FUNCTION record_lead_lifecycle() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  fields text[];
BEGIN
  IF NEW.merged_at IS DISTINCT FROM OLD.merged_at THEN
    RETURN NEW;
  END IF;
  fields := array_remove(ARRAY[
    CASE WHEN NEW.name IS DISTINCT FROM OLD.name THEN 'name' END,
    CASE WHEN (NEW.company,NEW.company_key) IS DISTINCT FROM (OLD.company,OLD.company_key) THEN 'company' END,
    CASE WHEN (NEW.email,NEW.email_key) IS DISTINCT FROM (OLD.email,OLD.email_key) THEN 'email' END,
    CASE WHEN (NEW.phone,NEW.phone_key) IS DISTINCT FROM (OLD.phone,OLD.phone_key) THEN 'phone' END,
    CASE WHEN (NEW.domain,NEW.domain_key) IS DISTINCT FROM (OLD.domain,OLD.domain_key) THEN 'domain' END,
    CASE WHEN NEW.archived_at IS DISTINCT FROM OLD.archived_at THEN 'archivedAt' END
  ],NULL);
  IF NEW.version<>OLD.version+1 OR OLD.archived_at IS NOT NULL OR OLD.merged_at IS NOT NULL
     OR (NEW.archived_at IS NOT NULL AND fields<>ARRAY['archivedAt']) THEN
    RAISE EXCEPTION 'Invalid lead lifecycle transition' USING ERRCODE='23514';
  END IF;
  INSERT INTO public.lead_lifecycle_audit(tenant_id,lead_id,version,operation,changed_fields,actor,request_id)
  VALUES (NEW.tenant_id,NEW.id,NEW.version,
    CASE WHEN NEW.archived_at IS NULL THEN 'lead.edited' ELSE 'lead.archived' END,
    fields,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid);
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION record_lead_lifecycle() FROM PUBLIC;
CREATE TRIGGER lead_lifecycle_recorded AFTER UPDATE ON leads FOR EACH ROW EXECUTE FUNCTION record_lead_lifecycle();

CREATE OR REPLACE FUNCTION apply_lead_merge() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended(NEW.tenant_id::text,0));
  IF NEW.tenant_id IS DISTINCT FROM public.workspace_id()
     OR NEW.actor IS DISTINCT FROM public.actor_id() OR NOT public.team_manager() THEN
    RAISE EXCEPTION 'Lead merge permission denied' USING ERRCODE='42501';
  END IF;
  IF EXISTS (SELECT FROM public.lead_merges WHERE tenant_id=NEW.tenant_id AND survivor_id=NEW.source_id)
     OR NOT EXISTS (SELECT FROM public.leads WHERE tenant_id=NEW.tenant_id AND id=NEW.survivor_id AND merged_at IS NULL AND archived_at IS NULL) THEN
    RAISE EXCEPTION 'Lead merge would change an existing canonical reference' USING ERRCODE='23505';
  END IF;

  UPDATE public.leads SET merged_at=NEW.created_at,version=version+1
  WHERE tenant_id=NEW.tenant_id AND id=NEW.source_id AND merged_at IS NULL AND archived_at IS NULL;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Source lead is no longer available for merge' USING ERRCODE='23505';
  END IF;

  INSERT INTO public.lead_audit(tenant_id,lead_id,operation,actor,request_id)
    VALUES (NEW.tenant_id,NEW.source_id,'lead.merged',NEW.actor,NEW.request_id);
  RETURN NEW;
END
$$;
