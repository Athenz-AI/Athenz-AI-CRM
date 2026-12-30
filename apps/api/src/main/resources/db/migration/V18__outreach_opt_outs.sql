-- Append-only record of who opted out or was restored, by which channel, why and when.
CREATE TABLE outreach_events (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  operation text NOT NULL CHECK (operation IN ('OPTED_OUT','RESTORED')),
  lead_id uuid,
  contact_id uuid,
  channel text CHECK (channel IN ('EMAIL','PHONE','LIVE_CALL','WEB','IN_PERSON','OTHER')),
  reason varchar(500) NOT NULL CHECK (btrim(reason)<>''),
  evidence varchar(500) NOT NULL DEFAULT '',
  cancelled_runs integer NOT NULL DEFAULT 0,
  in_flight integer NOT NULL DEFAULT 0,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id),
  CHECK (num_nonnulls(lead_id,contact_id)=1),
  CHECK ((operation='OPTED_OUT')=(channel IS NOT NULL)),
  CHECK (operation='OPTED_OUT' OR length(btrim(evidence))>=8)
);
CREATE INDEX outreach_event_lead ON outreach_events(tenant_id,lead_id,created_at) WHERE lead_id IS NOT NULL;
CREATE INDEX outreach_event_contact ON outreach_events(tenant_id,contact_id,created_at) WHERE contact_id IS NOT NULL;

-- One active row per suppressed person key. Addresses use the normalized keys stored on leads and contacts.
CREATE TABLE outreach_suppressions (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  kind text NOT NULL CHECK (kind IN ('LEAD','CONTACT','EMAIL','PHONE')),
  value_key varchar(254) NOT NULL CHECK (value_key<>''),
  opted_out_event uuid NOT NULL,
  restored_event uuid,
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,opted_out_event) REFERENCES outreach_events(tenant_id,id) DEFERRABLE INITIALLY DEFERRED,
  FOREIGN KEY (tenant_id,restored_event) REFERENCES outreach_events(tenant_id,id) DEFERRABLE INITIALLY DEFERRED
);
CREATE UNIQUE INDEX outreach_active ON outreach_suppressions(tenant_id,kind,value_key) WHERE restored_event IS NULL;
CREATE INDEX conversion_contact ON lead_conversions(tenant_id,contact_id);
CREATE INDEX agent_outreach ON agent_runs(tenant_id,lead_id)
  WHERE mode IN ('EMAIL','VOICE') AND status IN ('QUEUED','RUNNING','REVIEW','APPROVED');

ALTER TABLE outreach_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE outreach_events FORCE ROW LEVEL SECURITY;
ALTER TABLE outreach_suppressions ENABLE ROW LEVEL SECURITY;
ALTER TABLE outreach_suppressions FORCE ROW LEVEL SECURITY;

-- The migration role owns the fixed functions below. Every policy stays inside the current workspace.
CREATE POLICY outreach_lookup ON leads FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY outreach_lookup ON contacts FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY outreach_lookup ON lead_merges FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY outreach_lookup ON agent_runs FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY outreach_cancel ON agent_runs FOR UPDATE TO crm_migrator
  USING (tenant_id=workspace_id()) WITH CHECK (tenant_id=workspace_id() AND status='CANCELLED');
CREATE POLICY outreach_lookup ON gmail_delivery FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY outreach_cancel ON gmail_delivery FOR UPDATE TO crm_migrator
  USING (tenant_id=workspace_id()) WITH CHECK (tenant_id=workspace_id() AND state='CANCELLED');
CREATE POLICY outreach_apply ON outreach_suppressions TO crm_migrator
  USING (tenant_id=workspace_id()) WITH CHECK (tenant_id=workspace_id());
CREATE POLICY outreach_refusal ON outreach_events FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id() AND operation='OPTED_OUT');

CREATE POLICY outreach_record ON outreach_events FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND actor=actor_id()
  AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
  AND field_record_visible(CASE WHEN lead_id IS NULL THEN 'contacts' ELSE 'leads' END,coalesce(lead_id,contact_id),false)
  AND (operation='OPTED_OUT' OR team_manager())
);
CREATE POLICY outreach_history ON outreach_events FOR SELECT TO crm_app
  USING (tenant_id=workspace_id() AND (team_manager() OR (actor=actor_id() AND lead_role() IS NOT NULL)));
GRANT SELECT, INSERT (tenant_id,operation,lead_id,contact_id,channel,reason,evidence,actor,request_id)
  ON outreach_events TO crm_app;

-- Every key that identifies one person: the record, its merge and conversion links, and all their addresses.
CREATE FUNCTION outreach_keys(record_kind text, record_key uuid) RETURNS TABLE(kind text, value_key text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  WITH people AS (
    SELECT record_key AS id WHERE record_kind='contacts'
    UNION SELECT c.contact_id FROM public.lead_conversions c
      WHERE record_kind='leads' AND c.tenant_id=public.workspace_id() AND c.lead_id=record_key
  ), enquiries AS (
    SELECT record_key AS id WHERE record_kind='leads'
    UNION SELECT c.lead_id FROM public.lead_conversions c JOIN people p ON p.id=c.contact_id
      WHERE c.tenant_id=public.workspace_id()
  ), history AS (
    SELECT id FROM enquiries
    UNION SELECT m.source_id FROM public.lead_merges m JOIN enquiries e ON e.id=m.survivor_id
      WHERE m.tenant_id=public.workspace_id()
  ), addresses AS (
    SELECT l.email_key,l.phone_key FROM public.leads l JOIN history h ON h.id=l.id
      WHERE l.tenant_id=public.workspace_id()
    UNION SELECT c.email_key,c.phone_key FROM public.contacts c JOIN people p ON p.id=c.id
      WHERE c.tenant_id=public.workspace_id()
  )
  SELECT 'LEAD',id::text FROM history
  UNION SELECT 'CONTACT',id::text FROM people
  UNION SELECT 'EMAIL',email_key FROM addresses WHERE email_key<>''
  UNION SELECT 'PHONE',phone_key FROM addresses WHERE phone_key<>''
$$;
REVOKE ALL ON FUNCTION outreach_keys(text,uuid) FROM PUBLIC;

CREATE FUNCTION outreach_blocked(record_kind text, record_key uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (
    SELECT FROM public.outreach_keys(record_kind,record_key) k
    JOIN public.outreach_suppressions s ON s.kind=k.kind AND s.value_key=k.value_key
    WHERE s.tenant_id=public.workspace_id() AND s.restored_event IS NULL
  )
$$;
REVOKE ALL ON FUNCTION outreach_blocked(text,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION outreach_blocked(text,uuid) TO crm_app;

ALTER TABLE gmail_delivery DROP CONSTRAINT gmail_delivery_state_check;
ALTER TABLE gmail_delivery ADD CONSTRAINT gmail_delivery_state_check
  CHECK (state IN ('PENDING','SENDING','ACCEPTED','REJECTED','UNKNOWN','CANCELLED'));

-- agent_runs are private to each actor, so only this trigger may cancel another member's outreach.
CREATE FUNCTION apply_outreach_event() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  record_kind text := CASE WHEN NEW.lead_id IS NULL THEN 'contacts' ELSE 'leads' END;
  record_key uuid := coalesce(NEW.lead_id,NEW.contact_id);
BEGIN
  IF NEW.tenant_id IS DISTINCT FROM public.workspace_id() OR NEW.actor IS DISTINCT FROM public.actor_id() THEN
    RAISE EXCEPTION 'Outreach event denied' USING ERRCODE='42501';
  END IF;
  PERFORM pg_advisory_xact_lock(hashtextextended(NEW.tenant_id::text,0));

  IF NEW.operation='RESTORED' THEN
    IF NOT public.team_manager() THEN
      RAISE EXCEPTION 'Outreach restore denied' USING ERRCODE='42501';
    END IF;
    UPDATE public.outreach_suppressions s SET restored_event=NEW.id
    FROM public.outreach_keys(record_kind,record_key) k
    WHERE s.tenant_id=NEW.tenant_id AND s.kind=k.kind AND s.value_key=k.value_key AND s.restored_event IS NULL;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'No active opt-out' USING ERRCODE='23505';
    END IF;
    RETURN NEW;
  END IF;

  INSERT INTO public.outreach_suppressions(tenant_id,kind,value_key,opted_out_event)
    SELECT NEW.tenant_id,k.kind,k.value_key,NEW.id FROM public.outreach_keys(record_kind,record_key) k
    ON CONFLICT DO NOTHING;
  UPDATE public.gmail_delivery SET state='CANCELLED'
    WHERE tenant_id=NEW.tenant_id AND state='PENDING' AND public.outreach_blocked('leads',lead_id);
  -- Runs that already reached the provider keep their history.
  UPDATE public.agent_runs r SET status='CANCELLED',reviewed_at=now()
    WHERE r.tenant_id=NEW.tenant_id AND r.mode IN ('EMAIL','VOICE')
      AND r.status IN ('QUEUED','RUNNING','REVIEW','APPROVED')
      AND NOT EXISTS (SELECT FROM public.gmail_delivery d WHERE d.tenant_id=r.tenant_id AND d.actor=r.actor
                      AND d.run_id=r.id AND d.state<>'CANCELLED')
      AND public.outreach_blocked('leads',r.lead_id);
  GET DIAGNOSTICS NEW.cancelled_runs = ROW_COUNT;
  SELECT count(*) INTO NEW.in_flight FROM public.gmail_delivery
    WHERE tenant_id=NEW.tenant_id AND state='SENDING' AND submitted_at>now()-interval '5 minutes'
      AND public.outreach_blocked('leads',lead_id);
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION apply_outreach_event() FROM PUBLIC;
CREATE TRIGGER outreach_event_applied BEFORE INSERT ON outreach_events
  FOR EACH ROW EXECUTE FUNCTION apply_outreach_event();

-- Permission basis becomes editable through one audited path. It never touches a suppression.
GRANT UPDATE (permission_basis) ON leads TO crm_app;
ALTER TABLE lead_lifecycle_audit ADD COLUMN evidence varchar(500) NOT NULL DEFAULT '';
ALTER TABLE lead_lifecycle_audit DROP CONSTRAINT lead_lifecycle_audit_changed_fields_check;
ALTER TABLE lead_lifecycle_audit ADD CONSTRAINT lead_lifecycle_audit_changed_fields_check CHECK (
  changed_fields <@ ARRAY['name','company','email','phone','domain','permissionBasis','archivedAt']
);
ALTER TABLE lead_lifecycle_audit ADD CONSTRAINT lead_permission_evidence CHECK (
  NOT 'permissionBasis'=ANY(changed_fields) OR length(btrim(evidence))>=8
);
CREATE OR REPLACE FUNCTION record_lead_lifecycle() RETURNS trigger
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
    CASE WHEN NEW.permission_basis IS DISTINCT FROM OLD.permission_basis THEN 'permissionBasis' END,
    CASE WHEN NEW.archived_at IS DISTINCT FROM OLD.archived_at THEN 'archivedAt' END
  ],NULL);
  IF NEW.version<>OLD.version+1 OR OLD.archived_at IS NOT NULL OR OLD.merged_at IS NOT NULL
     OR (NEW.archived_at IS NOT NULL AND fields<>ARRAY['archivedAt']) THEN
    RAISE EXCEPTION 'Invalid lead lifecycle transition' USING ERRCODE='23514';
  END IF;
  INSERT INTO public.lead_lifecycle_audit(tenant_id,lead_id,version,operation,changed_fields,actor,request_id,evidence)
  VALUES (NEW.tenant_id,NEW.id,NEW.version,
    CASE WHEN NEW.archived_at IS NULL THEN 'lead.edited' ELSE 'lead.archived' END,
    fields,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid,
    CASE WHEN 'permissionBasis'=ANY(fields) THEN coalesce(current_setting('crm.evidence',true),'') ELSE '' END);
  RETURN NEW;
END
$$;

-- A lead entered or marked as "Do not contact" is a refusal by that person, not only by that row.
CREATE FUNCTION suppress_refused_lead() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  INSERT INTO public.outreach_events(tenant_id,operation,lead_id,channel,reason,actor,request_id)
  VALUES (NEW.tenant_id,'OPTED_OUT',NEW.id,'OTHER','Permission basis recorded as Do not contact',
          public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid);
  RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION suppress_refused_lead() FROM PUBLIC;
CREATE TRIGGER lead_refused AFTER INSERT OR UPDATE OF permission_basis ON leads
  FOR EACH ROW WHEN (NEW.permission_basis='DO_NOT_CONTACT') EXECUTE FUNCTION suppress_refused_lead();

-- Carry existing refusals forward, one workspace at a time so the policies above stay in force.
DO $$
DECLARE
  workspace record;
  refused record;
BEGIN
  FOR workspace IN SELECT tenant_id FROM workspaces LOOP
    PERFORM set_config('crm.tenant',workspace.tenant_id::text,true);
    FOR refused IN SELECT id,created_by FROM leads
        WHERE tenant_id=workspace.tenant_id AND permission_basis='DO_NOT_CONTACT' ORDER BY created_at,id LOOP
      PERFORM set_config('crm.actor',refused.created_by::text,true);
      INSERT INTO outreach_events(tenant_id,operation,lead_id,channel,reason,actor,request_id)
      VALUES (workspace.tenant_id,'OPTED_OUT',refused.id,'OTHER',
              'Recorded as Do not contact before opt-out tracking',refused.created_by,gen_random_uuid());
    END LOOP;
  END LOOP;
  PERFORM set_config('crm.tenant','',true);
  PERFORM set_config('crm.actor','',true);
END $$;
