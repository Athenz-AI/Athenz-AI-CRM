ALTER TABLE leads ADD COLUMN merged_at timestamptz;

CREATE TABLE lead_merges (
  tenant_id uuid NOT NULL,
  source_id uuid NOT NULL,
  survivor_id uuid NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,source_id),
  UNIQUE (tenant_id,actor,request_key),
  CHECK (source_id<>survivor_id),
  FOREIGN KEY (tenant_id,source_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,survivor_id) REFERENCES leads(tenant_id,id)
);
CREATE INDEX lead_merge_survivor ON lead_merges(tenant_id,survivor_id);
ALTER TABLE lead_merges ENABLE ROW LEVEL SECURITY;
ALTER TABLE lead_merges FORCE ROW LEVEL SECURITY;
CREATE POLICY lead_merge_read ON lead_merges FOR SELECT TO crm_app,crm_migrator
  USING (tenant_id=workspace_id() AND team_manager());
CREATE POLICY lead_merge_insert ON lead_merges FOR INSERT TO crm_app
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id() AND team_manager());
GRANT SELECT ON lead_merges TO crm_app;
GRANT INSERT (tenant_id,source_id,survivor_id,actor,request_key,request_id) ON lead_merges TO crm_app;

ALTER TABLE lead_audit DROP CONSTRAINT lead_audit_operation_check;
ALTER TABLE lead_audit ADD CHECK (operation IN ('lead.created','lead.merged'));
CREATE POLICY lead_merge_lookup ON leads FOR SELECT TO crm_migrator
  USING (tenant_id=workspace_id() AND team_manager());
CREATE POLICY lead_merge_mark ON leads FOR UPDATE TO crm_migrator
  USING (tenant_id=workspace_id() AND team_manager())
  WITH CHECK (tenant_id=workspace_id() AND team_manager());

CREATE FUNCTION apply_lead_merge() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended(NEW.tenant_id::text,0));
  IF NEW.tenant_id IS DISTINCT FROM public.workspace_id()
     OR NEW.actor IS DISTINCT FROM public.actor_id() OR NOT public.team_manager() THEN
    RAISE EXCEPTION 'Lead merge permission denied' USING ERRCODE='42501';
  END IF;
  IF EXISTS (SELECT FROM public.lead_merges WHERE tenant_id=NEW.tenant_id AND survivor_id=NEW.source_id)
     OR NOT EXISTS (SELECT FROM public.leads WHERE tenant_id=NEW.tenant_id AND id=NEW.survivor_id AND merged_at IS NULL) THEN
    RAISE EXCEPTION 'Lead merge would change an existing canonical reference' USING ERRCODE='23505';
  END IF;

  UPDATE public.leads SET merged_at=NEW.created_at,version=version+1
  WHERE tenant_id=NEW.tenant_id AND id=NEW.source_id AND merged_at IS NULL;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Source lead is no longer available for merge' USING ERRCODE='23505';
  END IF;

  INSERT INTO public.lead_audit(tenant_id,lead_id,operation,actor,request_id)
    VALUES (NEW.tenant_id,NEW.source_id,'lead.merged',NEW.actor,NEW.request_id);
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION apply_lead_merge() FROM PUBLIC;
CREATE TRIGGER lead_merge_applied BEFORE INSERT ON lead_merges
  FOR EACH ROW EXECUTE FUNCTION apply_lead_merge();
