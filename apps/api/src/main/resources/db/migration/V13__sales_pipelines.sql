CREATE TABLE pipelines (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  name varchar(80) NOT NULL CHECK (btrim(name) <> ''),
  version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid,
  fingerprint bytea CHECK (octet_length(fingerprint) = 32),
  PRIMARY KEY (tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key),
  CHECK ((request_key IS NULL) = (fingerprint IS NULL))
);
CREATE UNIQUE INDEX pipeline_name ON pipelines (tenant_id,lower(name));

CREATE TABLE pipeline_stages (
  tenant_id uuid NOT NULL,
  pipeline_id uuid NOT NULL,
  version bigint NOT NULL CHECK (version > 0),
  id uuid NOT NULL,
  position integer NOT NULL CHECK (position BETWEEN 1 AND 30),
  name varchar(80) NOT NULL CHECK (btrim(name) <> ''),
  probability integer NOT NULL CHECK (probability BETWEEN 0 AND 100),
  outcome text NOT NULL CHECK (outcome IN ('OPEN','WON','LOST')),
  PRIMARY KEY (tenant_id,pipeline_id,version,id),
  FOREIGN KEY (tenant_id,pipeline_id) REFERENCES pipelines (tenant_id,id),
  UNIQUE (tenant_id,pipeline_id,version,position),
  CHECK (outcome = 'OPEN' OR (outcome = 'WON' AND probability = 100)
                          OR (outcome = 'LOST' AND probability = 0))
);
CREATE UNIQUE INDEX pipeline_stage_name ON pipeline_stages (tenant_id,pipeline_id,version,lower(name));

CREATE TABLE pipeline_audit (
  tenant_id uuid NOT NULL,
  pipeline_id uuid NOT NULL,
  version bigint NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid,
  operation text NOT NULL CHECK (operation IN ('seeded','created','edited')),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,pipeline_id,version),
  FOREIGN KEY (tenant_id,pipeline_id) REFERENCES pipelines (tenant_id,id),
  CHECK ((operation = 'seeded') = (request_id IS NULL))
);

CREATE FUNCTION audit_pipeline() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  event text;
  request uuid;
BEGIN
  IF TG_OP = 'UPDATE' THEN
    IF NEW.version <> OLD.version + 1 THEN
      RAISE EXCEPTION 'Invalid pipeline version' USING ERRCODE = '23514';
    END IF;
    event := 'edited';
  ELSIF NEW.request_key IS NULL THEN
    event := 'seeded';
  ELSE
    event := 'created';
  END IF;
  IF event <> 'seeded' THEN
    request := nullif(current_setting('crm.request',true),'')::uuid;
  END IF;
  INSERT INTO public.pipeline_audit (tenant_id,pipeline_id,version,actor,request_id,operation)
  VALUES (NEW.tenant_id,NEW.id,NEW.version,coalesce(public.actor_id(),NEW.created_by),request,event);
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION audit_pipeline() FROM PUBLIC;
CREATE TRIGGER pipeline_event AFTER INSERT OR UPDATE ON pipelines
  FOR EACH ROW EXECUTE FUNCTION audit_pipeline();

CREATE FUNCTION seed_agency_pipeline(scope_id uuid, creator_id uuid) RETURNS void
LANGUAGE sql SET search_path=pg_catalog,public,pg_temp AS $$
  WITH seeded AS (
    INSERT INTO public.pipelines (tenant_id,name,created_by)
    VALUES (scope_id,'Agency',creator_id) RETURNING tenant_id,id,version
  )
  INSERT INTO public.pipeline_stages (tenant_id,pipeline_id,version,id,position,name,probability,outcome)
  SELECT tenant_id,id,version,gen_random_uuid(),s.position,s.name,s.probability,s.outcome
  FROM seeded CROSS JOIN (VALUES
    (1,'New',5,'OPEN'), (2,'Contacted',10,'OPEN'), (3,'Qualified',25,'OPEN'),
    (4,'Discovery booked',40,'OPEN'), (5,'Proposal sent',60,'OPEN'),
    (6,'Negotiation',80,'OPEN'), (7,'Won',100,'WON'), (8,'Lost',0,'LOST')
  ) AS s(position,name,probability,outcome)
$$;
REVOKE ALL ON FUNCTION seed_agency_pipeline(uuid,uuid) FROM PUBLIC;
SELECT seed_agency_pipeline(tenant_id,creator) FROM workspaces;

CREATE FUNCTION seed_workspace_pipeline() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  PERFORM public.seed_agency_pipeline(NEW.tenant_id,NEW.creator);
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION seed_workspace_pipeline() FROM PUBLIC;
CREATE TRIGGER workspace_pipeline AFTER INSERT ON workspaces
  FOR EACH ROW EXECUTE FUNCTION seed_workspace_pipeline();

CREATE FUNCTION validate_pipeline_revision() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  pipeline_key uuid;
  stage_count integer;
BEGIN
  IF TG_TABLE_NAME = 'pipelines' THEN
    pipeline_key := NEW.id;
  ELSE
    pipeline_key := NEW.pipeline_id;
  END IF;
  SELECT count(*) INTO stage_count FROM public.pipeline_stages
    WHERE tenant_id = NEW.tenant_id AND pipeline_id = pipeline_key AND version = NEW.version;
  IF stage_count < 3 OR EXISTS (
    SELECT FROM public.pipeline_stages
    WHERE tenant_id = NEW.tenant_id AND pipeline_id = pipeline_key AND version = NEW.version
      AND (position > stage_count OR outcome <> CASE
        WHEN position = stage_count THEN 'LOST' WHEN position = stage_count - 1 THEN 'WON' ELSE 'OPEN' END)
  ) THEN
    RAISE EXCEPTION 'Invalid pipeline stage order' USING ERRCODE = '23514';
  END IF;
  IF TG_OP = 'UPDATE' AND EXISTS (
    SELECT FROM public.pipeline_stages previous
    WHERE previous.tenant_id = NEW.tenant_id AND previous.pipeline_id = pipeline_key AND previous.version = OLD.version
      AND NOT EXISTS (
        SELECT FROM public.pipeline_stages current_stage
        WHERE current_stage.tenant_id = previous.tenant_id AND current_stage.pipeline_id = previous.pipeline_id
          AND current_stage.version = NEW.version AND current_stage.id = previous.id
          AND current_stage.outcome = previous.outcome
      )
  ) THEN
    RAISE EXCEPTION 'Pipeline lost a stage identity or outcome' USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION validate_pipeline_revision() FROM PUBLIC;
CREATE CONSTRAINT TRIGGER pipeline_revision AFTER INSERT OR UPDATE ON pipelines
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_pipeline_revision();
CREATE CONSTRAINT TRIGGER pipeline_stage_revision AFTER INSERT ON pipeline_stages
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_pipeline_revision();

ALTER TABLE pipelines ENABLE ROW LEVEL SECURITY;
ALTER TABLE pipelines FORCE ROW LEVEL SECURITY;
CREATE POLICY pipeline_read ON pipelines FOR SELECT TO crm_app
  USING (tenant_id = workspace_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP'));
CREATE POLICY pipeline_create ON pipelines FOR INSERT TO crm_app
  WITH CHECK (tenant_id = workspace_id() AND team_manager() AND created_by = actor_id() AND request_key IS NOT NULL);
CREATE POLICY pipeline_edit ON pipelines FOR UPDATE TO crm_app
  USING (tenant_id = workspace_id() AND team_manager());
CREATE POLICY pipeline_seed_read ON pipelines FOR SELECT TO crm_migrator
  USING (tenant_id = workspace_id());
CREATE POLICY pipeline_seed ON pipelines FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id = workspace_id() AND created_by = actor_id() AND request_key IS NULL);
GRANT SELECT, INSERT (tenant_id,name,created_by,request_key,fingerprint), UPDATE (name,version) ON pipelines TO crm_app;

ALTER TABLE pipeline_stages ENABLE ROW LEVEL SECURITY;
ALTER TABLE pipeline_stages FORCE ROW LEVEL SECURITY;
CREATE POLICY stage_read ON pipeline_stages FOR SELECT TO crm_app
  USING (tenant_id = workspace_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP'));
CREATE POLICY stage_insert ON pipeline_stages FOR INSERT TO crm_app
  WITH CHECK (tenant_id = workspace_id() AND team_manager() AND EXISTS (
    SELECT FROM pipelines p
    WHERE p.tenant_id = pipeline_stages.tenant_id AND p.id = pipeline_stages.pipeline_id
      AND p.version = pipeline_stages.version
  ));
CREATE POLICY stage_system_read ON pipeline_stages FOR SELECT TO crm_migrator
  USING (tenant_id = workspace_id());
CREATE POLICY stage_seed ON pipeline_stages FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id = workspace_id());
GRANT SELECT, INSERT ON pipeline_stages TO crm_app;

ALTER TABLE pipeline_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE pipeline_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY pipeline_audit_append ON pipeline_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id = workspace_id() AND actor = actor_id());
