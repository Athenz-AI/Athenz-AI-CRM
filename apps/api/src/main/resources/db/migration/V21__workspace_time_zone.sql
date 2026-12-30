-- "Today" and due dates follow the workspace, not the server.
ALTER TABLE workspaces ADD COLUMN time_zone text NOT NULL DEFAULT 'Asia/Kolkata' CHECK (btrim(time_zone)<>'');
GRANT UPDATE (time_zone,version) ON workspaces TO crm_app;
CREATE POLICY configure ON workspaces FOR UPDATE TO crm_app
  USING (tenant_id=workspace_id() AND team_manager()) WITH CHECK (tenant_id=workspace_id() AND team_manager());

CREATE TABLE workspace_audit (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  version bigint NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  previous_zone text NOT NULL,
  next_zone text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,version)
);
ALTER TABLE workspace_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE workspace_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY workspace_audit_append ON workspace_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());
CREATE FUNCTION record_workspace_change() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF NEW.version<>OLD.version+1 OR NOT EXISTS (SELECT FROM pg_catalog.pg_timezone_names WHERE name=NEW.time_zone) THEN
    RAISE EXCEPTION 'Invalid workspace change' USING ERRCODE='23514';
  END IF;
  INSERT INTO public.workspace_audit(tenant_id,version,actor,request_id,previous_zone,next_zone)
  VALUES (NEW.tenant_id,NEW.version,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid,OLD.time_zone,NEW.time_zone);
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION record_workspace_change() FROM PUBLIC;
CREATE TRIGGER workspace_changed AFTER UPDATE ON workspaces FOR EACH ROW EXECUTE FUNCTION record_workspace_change();
