ALTER TABLE deals
  ADD COLUMN request_key uuid,
  ADD COLUMN fingerprint bytea CHECK (octet_length(fingerprint) = 32),
  ADD COLUMN outcome text NOT NULL DEFAULT 'OPEN',
  ADD COLUMN amount numeric(19,4),
  ADD COLUMN currency varchar(3),
  ADD COLUMN close_date date,
  ADD COLUMN lost_reason varchar(500),
  ADD UNIQUE (tenant_id,created_by,request_key),
  ADD CHECK ((request_key IS NULL) = (fingerprint IS NULL)),
  ADD CHECK (
    (outcome = 'OPEN' AND amount IS NULL AND currency IS NULL AND close_date IS NULL AND lost_reason IS NULL)
    OR (outcome = 'WON' AND amount IS NOT NULL AND amount > 0 AND currency IS NOT NULL
        AND currency ~ '^[A-Z]{3}$' AND close_date IS NOT NULL AND lost_reason IS NULL)
    OR (outcome = 'LOST' AND lost_reason IS NOT NULL AND btrim(lost_reason) <> ''
        AND amount IS NULL AND currency IS NULL AND close_date IS NULL)
  );
GRANT INSERT (request_key,fingerprint) ON deals TO crm_app;
GRANT UPDATE (title,owner_id,pipeline_version,stage_id,outcome,amount,currency,close_date,lost_reason,archived_at,version)
  ON deals TO crm_app;

ALTER POLICY deal_create ON deals WITH CHECK (
  tenant_id = workspace_id() AND created_by = actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
  AND (
    owner_id = (SELECT id FROM members WHERE tenant_id = workspace_id() AND actor = actor_id() AND status = 'ACTIVE')
    OR (owner_id IS NULL AND request_key IS NOT NULL AND team_manager())
  )
  AND EXISTS (SELECT FROM accounts a WHERE a.tenant_id = deals.tenant_id AND a.id = deals.account_id AND a.archived_at IS NULL)
  AND EXISTS (
    SELECT FROM contacts c WHERE c.tenant_id = deals.tenant_id AND c.id = deals.contact_id
      AND c.account_id = deals.account_id AND c.archived_at IS NULL
  )
  AND EXISTS (
    SELECT FROM pipelines p JOIN pipeline_stages s
      ON s.tenant_id = p.tenant_id AND s.pipeline_id = p.id AND s.version = p.version
    WHERE p.tenant_id = deals.tenant_id AND p.id = deals.pipeline_id AND p.version = deals.pipeline_version
      AND s.id = deals.stage_id AND s.position = 1 AND s.outcome = 'OPEN'
  )
);
CREATE POLICY deal_edit ON deals FOR UPDATE TO crm_app
  USING (archived_at IS NULL AND tenant_id = workspace_id() AND (
    team_manager() OR owner_id = (SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id()
                                  AND status='ACTIVE' AND role IN ('MANAGER','REP'))
    OR sales_granted('deals',id,owner_id)
  ))
  WITH CHECK (tenant_id = workspace_id() AND (
    team_manager() OR owner_id = (SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id()
                                  AND status='ACTIVE' AND role IN ('MANAGER','REP'))
    OR sales_granted('deals',id,owner_id)
  ));

ALTER TABLE record_shares DROP CONSTRAINT record_shares_kind_check,
  ADD CHECK (kind IN ('leads','accounts','contacts','deals')),
  ADD COLUMN deal_id uuid GENERATED ALWAYS AS (CASE WHEN kind='deals' THEN record_id END) STORED,
  ADD FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id);
ALTER TABLE custom_fields DROP CONSTRAINT custom_fields_kind_check,
  ADD CHECK (kind IN ('leads','accounts','contacts','deals'));
ALTER TABLE custom_values
  ADD COLUMN deal_id uuid GENERATED ALWAYS AS (CASE WHEN kind='deals' THEN record_id END) STORED,
  ADD FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id);

CREATE OR REPLACE FUNCTION field_record_visible(record_kind text, record_key uuid, require_active boolean)
RETURNS boolean LANGUAGE sql STABLE SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT CASE record_kind
    WHEN 'leads' THEN EXISTS (
      SELECT FROM public.leads WHERE tenant_id=public.workspace_id() AND id=record_key
        AND (NOT require_active OR (archived_at IS NULL AND merged_at IS NULL)))
    WHEN 'accounts' THEN EXISTS (
      SELECT FROM public.accounts WHERE tenant_id=public.workspace_id() AND id=record_key
        AND (NOT require_active OR archived_at IS NULL))
    WHEN 'contacts' THEN EXISTS (
      SELECT FROM public.contacts WHERE tenant_id=public.workspace_id() AND id=record_key
        AND (NOT require_active OR archived_at IS NULL))
    WHEN 'deals' THEN EXISTS (
      SELECT FROM public.deals WHERE tenant_id=public.workspace_id() AND id=record_key
        AND (NOT require_active OR archived_at IS NULL))
    ELSE false
  END
$$;

DROP TRIGGER deal_requires_conversion ON deals;
CREATE CONSTRAINT TRIGGER deal_requires_conversion AFTER INSERT ON deals
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.request_key IS NULL)
  EXECUTE FUNCTION require_conversion_receipt();

ALTER POLICY conversion_create ON lead_conversions WITH CHECK (
  tenant_id=workspace_id() AND actor=actor_id()
  AND EXISTS (
    SELECT FROM leads l WHERE l.tenant_id=lead_conversions.tenant_id AND l.id=lead_conversions.lead_id
      AND l.qualified_at IS NOT NULL AND l.merged_at IS NULL AND l.archived_at IS NULL
  )
  AND EXISTS (
    SELECT FROM deals d WHERE d.tenant_id=lead_conversions.tenant_id AND d.id=lead_conversions.deal_id
      AND d.created_by=actor_id() AND d.account_id=lead_conversions.account_id
      AND d.contact_id=lead_conversions.contact_id AND d.archived_at IS NULL AND d.request_key IS NULL
  )
);

CREATE TABLE deal_stage_history (
  tenant_id uuid NOT NULL,
  deal_id uuid NOT NULL,
  version bigint NOT NULL,
  pipeline_id uuid NOT NULL,
  from_stage_id uuid,
  from_pipeline_version bigint,
  to_stage_id uuid NOT NULL,
  to_pipeline_version bigint NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  outcome text NOT NULL,
  amount numeric(19,4),
  currency varchar(3),
  close_date date,
  lost_reason varchar(500),
  PRIMARY KEY (tenant_id,deal_id,version),
  FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id),
  FOREIGN KEY (tenant_id,pipeline_id,from_pipeline_version,from_stage_id)
    REFERENCES pipeline_stages(tenant_id,pipeline_id,version,id),
  FOREIGN KEY (tenant_id,pipeline_id,to_pipeline_version,to_stage_id)
    REFERENCES pipeline_stages(tenant_id,pipeline_id,version,id)
);
CREATE TABLE deal_audit (
  tenant_id uuid NOT NULL,
  deal_id uuid NOT NULL,
  version bigint NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  operation text NOT NULL CHECK (operation IN ('created','edited','stage.changed','archived')),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,deal_id,version),
  FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id)
);

-- Existing conversion deals receive a creation event using the original receipt.
CREATE POLICY deal_migration_read ON deals FOR SELECT TO crm_migrator USING (true);
CREATE POLICY conversion_migration_read ON lead_conversions FOR SELECT TO crm_migrator USING (true);
INSERT INTO deal_stage_history
  (tenant_id,deal_id,version,pipeline_id,to_stage_id,to_pipeline_version,actor,request_id,created_at,outcome)
  SELECT d.tenant_id,d.id,d.version,d.pipeline_id,d.stage_id,d.pipeline_version,r.actor,r.request_id,d.created_at,d.outcome
  FROM deals d JOIN lead_conversions r ON r.tenant_id=d.tenant_id AND r.deal_id=d.id;
INSERT INTO deal_audit (tenant_id,deal_id,version,actor,request_id,operation,created_at)
  SELECT d.tenant_id,d.id,d.version,r.actor,r.request_id,'created',d.created_at
  FROM deals d JOIN lead_conversions r ON r.tenant_id=d.tenant_id AND r.deal_id=d.id;
DROP POLICY deal_migration_read ON deals;
DROP POLICY conversion_migration_read ON lead_conversions;

ALTER TABLE deal_stage_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE deal_stage_history FORCE ROW LEVEL SECURITY;
CREATE POLICY deal_history_read ON deal_stage_history FOR SELECT TO crm_app
  USING (tenant_id=workspace_id() AND EXISTS (
    SELECT FROM deals d WHERE d.tenant_id=deal_stage_history.tenant_id AND d.id=deal_stage_history.deal_id
  ));
CREATE POLICY deal_history_append ON deal_stage_history FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());
GRANT SELECT ON deal_stage_history TO crm_app;

ALTER TABLE deal_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE deal_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY deal_audit_append ON deal_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());

CREATE FUNCTION record_deal_lifecycle() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  request uuid := nullif(current_setting('crm.request',true),'')::uuid;
  previous_stage uuid;
  previous_revision bigint;
  event text := 'created';
BEGIN
  IF TG_OP = 'UPDATE' THEN
    IF OLD.archived_at IS NOT NULL OR NEW.version <> OLD.version + 1 THEN
      RAISE EXCEPTION 'Invalid deal version or archival state' USING ERRCODE='23514';
    END IF;
    IF NEW.owner_id IS DISTINCT FROM OLD.owner_id AND NOT public.team_manager() THEN
      RAISE EXCEPTION 'Deal reassignment denied' USING ERRCODE='42501';
    END IF;
    previous_stage := OLD.stage_id;
    previous_revision := OLD.pipeline_version;
    IF NEW.archived_at IS NOT NULL THEN
      event := 'archived';
      IF (NEW.title,NEW.owner_id,NEW.stage_id,NEW.pipeline_version,NEW.outcome,NEW.amount,
          NEW.currency,NEW.close_date,NEW.lost_reason) IS DISTINCT FROM
         (OLD.title,OLD.owner_id,OLD.stage_id,OLD.pipeline_version,OLD.outcome,OLD.amount,
          OLD.currency,OLD.close_date,OLD.lost_reason) THEN
        RAISE EXCEPTION 'Cannot edit and archive together' USING ERRCODE='23514';
      END IF;
    ELSIF NEW.stage_id <> OLD.stage_id THEN
      event := 'stage.changed';
      IF NOT EXISTS (
        SELECT FROM public.pipelines p JOIN public.pipeline_stages s
          ON s.tenant_id=p.tenant_id AND s.pipeline_id=p.id AND s.version=p.version
        WHERE p.tenant_id=NEW.tenant_id AND p.id=NEW.pipeline_id AND p.version=NEW.pipeline_version
          AND s.id=NEW.stage_id AND s.outcome=NEW.outcome
      ) THEN
        RAISE EXCEPTION 'Stage must use the current pipeline revision' USING ERRCODE='23514';
      END IF;
    ELSE
      event := 'edited';
      IF (NEW.pipeline_version,NEW.outcome,NEW.amount,NEW.currency,NEW.close_date,NEW.lost_reason) IS DISTINCT FROM
         (OLD.pipeline_version,OLD.outcome,OLD.amount,OLD.currency,OLD.close_date,OLD.lost_reason) THEN
        RAISE EXCEPTION 'Closing fields require a stage move' USING ERRCODE='23514';
      END IF;
    END IF;
  END IF;
  INSERT INTO public.deal_audit (tenant_id,deal_id,version,actor,request_id,operation)
    VALUES (NEW.tenant_id,NEW.id,NEW.version,public.actor_id(),request,event);
  IF event IN ('created','stage.changed') THEN
    INSERT INTO public.deal_stage_history (
      tenant_id,deal_id,version,pipeline_id,from_stage_id,from_pipeline_version,to_stage_id,
      to_pipeline_version,actor,request_id,outcome,amount,currency,close_date,lost_reason
    ) VALUES (
      NEW.tenant_id,NEW.id,NEW.version,NEW.pipeline_id,previous_stage,previous_revision,NEW.stage_id,
      NEW.pipeline_version,public.actor_id(),request,NEW.outcome,NEW.amount,NEW.currency,NEW.close_date,NEW.lost_reason
    );
  END IF;
  RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION record_deal_lifecycle() FROM PUBLIC;
CREATE TRIGGER deal_lifecycle_event AFTER INSERT OR UPDATE ON deals
  FOR EACH ROW EXECUTE FUNCTION record_deal_lifecycle();
CREATE TRIGGER deal_owner_event AFTER UPDATE OF owner_id ON deals
  FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id) EXECUTE FUNCTION audit_sales_access();
