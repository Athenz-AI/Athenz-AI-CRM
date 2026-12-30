-- Erasure ---------------------------------------------------------------------------------------------------------
-- Rows stay so that history, totals and links remain correct, but everything about the person is removed.
-- crm_app has no grant on erased_at, so only the functions below can take the erasure path through the audit triggers.
ALTER TABLE leads ADD COLUMN erased_at timestamptz;
ALTER TABLE contacts ADD COLUMN erased_at timestamptz;
CREATE TABLE erasures (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  lead_ids uuid[] NOT NULL,
  contact_ids uuid[] NOT NULL,
  cause text NOT NULL CHECK (cause IN ('REQUEST','RETENTION','REPLAY')),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,id)
);
CREATE INDEX erasures_recent ON erasures(tenant_id,created_at DESC);
ALTER TABLE erasures ENABLE ROW LEVEL SECURITY;
ALTER TABLE erasures FORCE ROW LEVEL SECURITY;
CREATE POLICY erasure_log ON erasures TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY erasure_history ON erasures FOR SELECT TO crm_app USING (tenant_id=workspace_id() AND team_manager());
GRANT SELECT ON erasures TO crm_app;

CREATE OR REPLACE FUNCTION record_lead_lifecycle() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  fields text[];
BEGIN
  IF NEW.merged_at IS DISTINCT FROM OLD.merged_at THEN RETURN NEW; END IF;
  -- Recorded in erasures instead. No version changes, because nobody can edit the lead afterwards.
  IF NEW.erased_at IS DISTINCT FROM OLD.erased_at THEN RETURN NEW; END IF;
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
DROP TRIGGER contact_changed ON contacts;
CREATE TRIGGER contact_created AFTER INSERT ON contacts FOR EACH ROW EXECUTE FUNCTION record_customer_change();
CREATE TRIGGER contact_changed AFTER UPDATE ON contacts FOR EACH ROW
  WHEN (NEW.erased_at IS NOT DISTINCT FROM OLD.erased_at) EXECUTE FUNCTION record_customer_change();
-- An erased refusal is already suppressed.
DROP TRIGGER lead_refused ON leads;
CREATE TRIGGER lead_refused AFTER INSERT OR UPDATE OF permission_basis ON leads
  FOR EACH ROW WHEN (NEW.permission_basis='DO_NOT_CONTACT' AND NEW.erased_at IS NULL) EXECUTE FUNCTION suppress_refused_lead();

DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['leads','contacts','activities','tasks','agent_runs','gmail_delivery','outreach_events'] LOOP
    EXECUTE format('CREATE POLICY erase ON %I FOR UPDATE TO crm_migrator USING (tenant_id=workspace_id()) WITH CHECK (tenant_id=workspace_id())',rel);
  END LOOP;
  -- Workspace closure removes every row. Each policy stays inside the one workspace being closed.
  FOR rel IN SELECT c.relname FROM pg_class c JOIN pg_attribute a ON a.attrelid=c.oid AND a.attname='tenant_id'
      WHERE c.relkind='r' AND c.relnamespace='public'::regnamespace LOOP
    EXECUTE format('CREATE POLICY purge ON %I FOR DELETE TO crm_migrator USING (tenant_id=workspace_id())',rel);
    EXECUTE format('CREATE POLICY purge_read ON %I FOR SELECT TO crm_migrator USING (tenant_id=workspace_id())',rel);
  END LOOP;
END $$;

-- An opt-out has to outlive the person's data, so after erasure only a one-way digest of the address remains.
CREATE FUNCTION address_digest(address text) RETURNS text
LANGUAGE sql STABLE SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT 'digest:'||encode(sha256(convert_to(public.workspace_id()::text||':'||address,'UTF8')),'hex')
$$;
REVOKE ALL ON FUNCTION address_digest(text) FROM PUBLIC;
-- A person has a handful of keys. The default guess of 1,000 makes the cached plan scan every opt-out in the workspace.
ALTER FUNCTION outreach_keys(text,uuid) ROWS 8;
CREATE OR REPLACE FUNCTION outreach_blocked(record_kind text, record_key uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (
    -- Two plain equality lookups per key. An IN list with the digest function cannot use the index.
    SELECT FROM public.outreach_keys(record_kind,record_key) k
    CROSS JOIN LATERAL (SELECT k.value_key AS wanted UNION ALL SELECT public.address_digest(k.value_key) WHERE k.kind IN ('EMAIL','PHONE')) v
    JOIN public.outreach_suppressions s ON s.kind=k.kind AND s.value_key=v.wanted
    WHERE s.tenant_id=public.workspace_id() AND s.restored_event IS NULL
  )
$$;
CREATE OR REPLACE FUNCTION suppressed_addresses(emails text[],phones text[]) RETURNS SETOF text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT given.address FROM (SELECT 'EMAIL' AS kind,unnest(emails) AS address UNION ALL SELECT 'PHONE',unnest(phones)) given
  WHERE public.lead_role() IN ('OWNER','ADMIN','MANAGER','REP') AND EXISTS (
    SELECT FROM (SELECT given.address AS wanted UNION ALL SELECT public.address_digest(given.address)) v
    JOIN public.outreach_suppressions s ON s.value_key=v.wanted
    WHERE s.tenant_id=public.workspace_id() AND s.restored_event IS NULL AND s.kind=given.kind)
$$;

-- Not callable by crm_app. The checked entry points and the restore replay use it.
CREATE FUNCTION erase_records(record_kind text,record_key uuid,why text) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  scope_id uuid := public.workspace_id();
  request uuid := coalesce(nullif(current_setting('crm.request',true),'')::uuid,gen_random_uuid());
  enquiries uuid[];
  people uuid[];
  addresses text[];
  related uuid[];
BEGIN
  PERFORM set_config('crm.request',request::text,true);
  PERFORM pg_advisory_xact_lock(hashtextextended(scope_id::text,0));
  SELECT coalesce(array_agg(value_key::uuid) FILTER (WHERE kind='LEAD'),'{}'),coalesce(array_agg(value_key::uuid) FILTER (WHERE kind='CONTACT'),'{}'),
      coalesce(array_agg(value_key) FILTER (WHERE kind IN ('EMAIL','PHONE')),'{}')
    INTO enquiries,people,addresses FROM public.outreach_keys(record_kind,record_key);
  IF NOT EXISTS (SELECT FROM public.leads WHERE tenant_id=scope_id AND id=ANY(enquiries) AND erased_at IS NULL)
     AND NOT EXISTS (SELECT FROM public.contacts WHERE tenant_id=scope_id AND id=ANY(people) AND erased_at IS NULL) THEN RETURN false; END IF;
  SELECT coalesce(array_agg(id),'{}') INTO related FROM public.deals WHERE tenant_id=scope_id AND contact_id=ANY(people);

  UPDATE public.agent_runs SET status=CASE WHEN status IN ('QUEUED','RUNNING','REVIEW','APPROVED') THEN 'CANCELLED' ELSE status END,
      draft='',revision='',lease_token=NULL,lease_until=NULL
    WHERE tenant_id=scope_id AND (lead_id=ANY(enquiries) OR deal_id=ANY(related));
  UPDATE public.gmail_delivery SET recipient='erased',evidence='Removed by erasure',state=CASE WHEN state='PENDING' THEN 'CANCELLED' ELSE state END
    WHERE tenant_id=scope_id AND lead_id=ANY(enquiries);
  UPDATE public.activities SET subject='Erased',body=''
    WHERE tenant_id=scope_id AND (lead_id=ANY(enquiries) OR contact_id=ANY(people) OR deal_id=ANY(related));
  UPDATE public.tasks SET title='Erased',details='',status=CASE WHEN status='OPEN' THEN 'CANCELLED' ELSE status END,version=version+1
    WHERE tenant_id=scope_id AND (lead_id=ANY(enquiries) OR contact_id=ANY(people) OR deal_id=ANY(related)) AND (title,details)<>('Erased','');
  UPDATE public.outreach_events SET reason='Erased',evidence=CASE WHEN operation='RESTORED' THEN 'Removed by erasure' ELSE '' END
    WHERE tenant_id=scope_id AND (lead_id=ANY(enquiries) OR contact_id=ANY(people));
  DELETE FROM public.custom_values WHERE tenant_id=scope_id AND (lead_id=ANY(enquiries) OR contact_id=ANY(people));
  UPDATE public.import_rows SET cells=NULL WHERE tenant_id=scope_id AND cells IS NOT NULL
    AND EXISTS (SELECT FROM unnest(cells) cell WHERE lower(cell)=ANY(addresses) OR regexp_replace(cell,'[ ().-]','','g')=ANY(addresses));
  UPDATE public.outreach_suppressions SET value_key=public.address_digest(value_key)
    WHERE tenant_id=scope_id AND kind IN ('EMAIL','PHONE') AND value_key=ANY(addresses) AND restored_event IS NULL
      AND NOT EXISTS (SELECT FROM public.outreach_suppressions o WHERE o.tenant_id=scope_id AND o.kind=outreach_suppressions.kind
        AND o.restored_event IS NULL AND o.value_key=public.address_digest(outreach_suppressions.value_key));
  DELETE FROM public.outreach_suppressions WHERE tenant_id=scope_id AND kind IN ('EMAIL','PHONE') AND value_key=ANY(addresses);

  -- Archive through the ordinary audited path first, then remove the content.
  UPDATE public.leads SET archived_at=clock_timestamp(),version=version+1
    WHERE tenant_id=scope_id AND id=ANY(enquiries) AND archived_at IS NULL AND merged_at IS NULL;
  UPDATE public.contacts SET archived_at=clock_timestamp(),version=version+1
    WHERE tenant_id=scope_id AND id=ANY(people) AND archived_at IS NULL;
  UPDATE public.leads SET erased_at=clock_timestamp(),name='Erased person',company='',company_key='',email='',email_key='',phone='',phone_key='',
      domain='',domain_key='',provenance='Removed by erasure' WHERE tenant_id=scope_id AND id=ANY(enquiries) AND erased_at IS NULL;
  UPDATE public.contacts SET erased_at=clock_timestamp(),name='Erased person',email='',email_key='',phone='',phone_key='',
      provenance='Removed by erasure' WHERE tenant_id=scope_id AND id=ANY(people) AND erased_at IS NULL;
  INSERT INTO public.erasures(tenant_id,lead_ids,contact_ids,cause,actor,request_id) VALUES (scope_id,enquiries,people,why,public.actor_id(),request);
  RETURN true;
END $$;
CREATE FUNCTION erase_person(record_kind text,record_key uuid) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF NOT public.team_manager() THEN RAISE EXCEPTION 'Erasure denied' USING ERRCODE='42501'; END IF;
  RETURN public.erase_records(record_kind,record_key,'REQUEST');
END $$;

-- Retention and closure -------------------------------------------------------------------------------------------
ALTER TABLE workspaces
  ADD COLUMN retention_months integer CHECK (retention_months BETWEEN 1 AND 120),
  ADD COLUMN retention_actor uuid REFERENCES identities,
  ADD COLUMN closes_at timestamptz,
  ADD COLUMN closed_by uuid REFERENCES identities,
  ADD COLUMN member_limit integer NOT NULL DEFAULT 25,
  ADD COLUMN record_limit integer NOT NULL DEFAULT 50000,
  ADD CHECK ((retention_months IS NULL)=(retention_actor IS NULL)),
  ADD CHECK ((closes_at IS NULL)=(closed_by IS NULL));
GRANT UPDATE (retention_months,retention_actor,closes_at,closed_by) ON workspaces TO crm_app;
ALTER TABLE workspace_audit ADD COLUMN operation text NOT NULL DEFAULT 'workspace.time_zone';
CREATE OR REPLACE FUNCTION record_workspace_change() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  change text := 'workspace.time_zone';
  prior text := OLD.time_zone;
  target text := NEW.time_zone;
BEGIN
  IF NEW.version<>OLD.version+1 OR NOT EXISTS (SELECT FROM pg_catalog.pg_timezone_names WHERE name=NEW.time_zone) THEN
    RAISE EXCEPTION 'Invalid workspace change' USING ERRCODE='23514';
  END IF;
  IF (NEW.retention_months,NEW.closes_at) IS DISTINCT FROM (OLD.retention_months,OLD.closes_at) THEN
    IF NOT public.team_owner() THEN RAISE EXCEPTION 'Workspace owner required' USING ERRCODE='42501'; END IF;
    IF NEW.closes_at IS DISTINCT FROM OLD.closes_at THEN
      IF NEW.closes_at<now()+interval '29 days' THEN RAISE EXCEPTION 'Closure needs thirty days' USING ERRCODE='23514'; END IF;
      change := CASE WHEN NEW.closes_at IS NULL THEN 'workspace.closure_cancelled' ELSE 'workspace.closure_requested' END;
      prior := coalesce(OLD.closes_at::date::text,'open'); target := coalesce(NEW.closes_at::date::text,'open');
    ELSE
      change := 'workspace.retention';
      prior := coalesce(OLD.retention_months||' months','off'); target := coalesce(NEW.retention_months||' months','off');
    END IF;
  END IF;
  INSERT INTO public.workspace_audit(tenant_id,version,actor,request_id,previous_zone,next_zone,operation)
  VALUES (NEW.tenant_id,NEW.version,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid,prior,target,change);
  RETURN NULL;
END $$;

-- One person per call, so each erasure commits on its own. A linked record still in use keeps everyone in the group.
CREATE FUNCTION apply_retention() RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  workspace record;
  target record;
BEGIN
  FOR workspace IN SELECT tenant_id,retention_months,retention_actor FROM public.workspaces WHERE retention_months IS NOT NULL ORDER BY tenant_id LOOP
    PERFORM set_config('crm.tenant',workspace.tenant_id::text,true),set_config('crm.actor',workspace.retention_actor::text,true),set_config('crm.request','',true);
    SELECT x.kind,x.id INTO target FROM (
      SELECT 'leads' AS kind,l.id,l.archived_at FROM public.leads l WHERE l.tenant_id=workspace.tenant_id AND l.erased_at IS NULL
        AND l.archived_at<now()-make_interval(months=>workspace.retention_months)
      UNION ALL SELECT 'contacts',c.id,c.archived_at FROM public.contacts c WHERE c.tenant_id=workspace.tenant_id AND c.erased_at IS NULL
        AND c.archived_at<now()-make_interval(months=>workspace.retention_months)
    ) x WHERE NOT EXISTS (
      SELECT FROM public.outreach_keys(x.kind,x.id) k
      LEFT JOIN public.leads l ON k.kind='LEAD' AND l.tenant_id=workspace.tenant_id AND l.id::text=k.value_key
      LEFT JOIN public.contacts c ON k.kind='CONTACT' AND c.tenant_id=workspace.tenant_id AND c.id::text=k.value_key
      WHERE k.kind IN ('LEAD','CONTACT') AND l.merged_at IS NULL AND coalesce(l.archived_at,c.archived_at,'infinity')>=now()-make_interval(months=>workspace.retention_months)
    ) AND NOT EXISTS (SELECT FROM public.deals d WHERE d.tenant_id=workspace.tenant_id AND d.archived_at IS NULL
        AND d.contact_id::text IN (SELECT value_key FROM public.outreach_keys(x.kind,x.id) WHERE kind='CONTACT'))
    ORDER BY x.archived_at LIMIT 1;
    IF FOUND THEN RETURN public.erase_records(target.kind,target.id,'RETENTION'); END IF;
  END LOOP;
  RETURN false;
END $$;

CREATE TABLE closed_workspaces (
  tenant_id uuid PRIMARY KEY,
  requested_until timestamptz NOT NULL,
  erased_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  row_count bigint NOT NULL
);
ALTER TABLE closed_workspaces ENABLE ROW LEVEL SECURITY;
ALTER TABLE closed_workspaces FORCE ROW LEVEL SECURITY;
CREATE POLICY closure_log ON closed_workspaces TO crm_migrator USING (true);

-- Children first. A test compares this list with the catalog, so a new table cannot be forgotten.
CREATE FUNCTION workspace_tables() RETURNS text[] LANGUAGE sql IMMUTABLE AS $$ SELECT ARRAY[
  'import_rows','import_jobs','gmail_delivery','gmail_accounts','agent_runs','outreach_suppressions','outreach_events','activities',
  'task_audit','tasks','custom_values','custom_field_audit','custom_fields','record_shares','sales_team_members','sales_teams','sales_access_audit',
  'lead_conversions','deal_stage_history','deal_audit','deals','pipeline_audit','pipeline_stages','pipelines','lead_merges','lead_qualification_audit',
  'lead_lifecycle_audit','lead_audit','leads','customer_audit','contacts','accounts','export_audit','erasures','workspace_usage','workspace_audit',
  'receipts','audit_log','members','workspaces'] $$;
REVOKE ALL ON FUNCTION workspace_tables() FROM PUBLIC;
CREATE FUNCTION purge_workspace(target uuid,until timestamptz) RETURNS bigint
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  rel text;
  removed bigint;
  total bigint := 0;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended(target::text,0));
  FOREACH rel IN ARRAY public.workspace_tables() LOOP
    EXECUTE format('DELETE FROM public.%I WHERE tenant_id=$1',rel) USING target;
    GET DIAGNOSTICS removed = ROW_COUNT;
    total := total+removed;
  END LOOP;
  INSERT INTO public.closed_workspaces(tenant_id,requested_until,row_count) VALUES (target,until,total);
  RETURN total;
END $$;
CREATE FUNCTION close_due_workspace() RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE due record;
BEGIN
  SELECT tenant_id,closed_by,closes_at INTO due FROM public.workspaces WHERE closes_at<=now() ORDER BY closes_at LIMIT 1;
  IF NOT FOUND THEN RETURN false; END IF;
  PERFORM set_config('crm.tenant',due.tenant_id::text,true),set_config('crm.actor',due.closed_by::text,true),set_config('crm.request',gen_random_uuid()::text,true);
  PERFORM public.purge_workspace(due.tenant_id,due.closes_at);
  RETURN true;
END $$;
REVOKE ALL ON FUNCTION erase_records(text,uuid,text),erase_person(text,uuid),apply_retention(),purge_workspace(uuid,timestamptz),close_due_workspace() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION erase_person(text,uuid),apply_retention(),close_due_workspace() TO crm_app;

-- Limits ----------------------------------------------------------------------------------------------------------
-- The runtime role cannot change a limit. An operator raises one with SQL, see infra/deploy/README.md.
CREATE TABLE workspace_usage (tenant_id uuid PRIMARY KEY REFERENCES workspaces,records bigint NOT NULL DEFAULT 0);
ALTER TABLE workspace_usage ENABLE ROW LEVEL SECURITY;
ALTER TABLE workspace_usage FORCE ROW LEVEL SECURITY;
CREATE POLICY usage_count ON workspace_usage TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY purge ON workspace_usage FOR DELETE TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY usage_read ON workspace_usage FOR SELECT TO crm_app USING (tenant_id=workspace_id() AND team_manager());
GRANT SELECT ON workspace_usage TO crm_app;
CREATE FUNCTION count_record() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE used bigint;
BEGIN
  INSERT INTO public.workspace_usage AS u(tenant_id,records) VALUES (NEW.tenant_id,1)
    ON CONFLICT (tenant_id) DO UPDATE SET records=u.records+1 RETURNING records INTO used;
  IF used>(SELECT record_limit FROM public.workspaces WHERE tenant_id=NEW.tenant_id) THEN
    RAISE EXCEPTION 'Workspace record limit reached' USING ERRCODE='54000';
  END IF;
  RETURN NULL;
END $$;
CREATE FUNCTION check_workspace_limit() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF TG_TABLE_NAME='members' THEN
    IF NEW.status<>'REVOKED' AND (SELECT count(*) FROM public.members WHERE tenant_id=NEW.tenant_id AND status<>'REVOKED')
        >(SELECT member_limit FROM public.workspaces WHERE tenant_id=NEW.tenant_id) THEN
      RAISE EXCEPTION 'Workspace member limit reached' USING ERRCODE='54000';
    END IF;
  ELSIF (SELECT count(*) FROM public.import_jobs WHERE tenant_id=NEW.tenant_id AND created_at>now()-interval '24 hours')>20 THEN
    RAISE EXCEPTION 'Workspace daily import limit reached' USING ERRCODE='54000';
  END IF;
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION count_record(),check_workspace_limit() FROM PUBLIC;
DO $$
DECLARE rel text;
DECLARE workspace record;
BEGIN
  FOREACH rel IN ARRAY ARRAY['leads','accounts','contacts','deals'] LOOP
    EXECUTE format('CREATE TRIGGER record_counted AFTER INSERT ON %I FOR EACH ROW EXECUTE FUNCTION count_record()',rel);
  END LOOP;
  FOR workspace IN SELECT tenant_id FROM workspaces LOOP
    PERFORM set_config('crm.tenant',workspace.tenant_id::text,true);
    INSERT INTO workspace_usage SELECT workspace.tenant_id,(SELECT count(*) FROM leads WHERE tenant_id=workspace.tenant_id)
      +(SELECT count(*) FROM accounts WHERE tenant_id=workspace.tenant_id)+(SELECT count(*) FROM contacts WHERE tenant_id=workspace.tenant_id)
      +(SELECT count(*) FROM deals WHERE tenant_id=workspace.tenant_id);
  END LOOP;
  PERFORM set_config('crm.tenant','',true);
END $$;
CREATE TRIGGER member_limited AFTER INSERT ON members FOR EACH ROW EXECUTE FUNCTION check_workspace_limit();
CREATE TRIGGER import_limited AFTER INSERT ON import_jobs FOR EACH ROW EXECUTE FUNCTION check_workspace_limit();
ALTER TABLE export_audit DROP CONSTRAINT export_audit_kind_check,
  ADD CONSTRAINT export_audit_kind_check CHECK (kind IN ('leads','accounts','contacts','deals','workspace'));

ALTER TABLE import_jobs DROP CONSTRAINT import_jobs_failure_check,
  ADD CONSTRAINT import_jobs_failure_check CHECK (failure IN ('','ACCESS_LOST','TIMED_OUT','LIMIT_REACHED'));
CREATE FUNCTION halt_import(job_tenant uuid,job uuid,token uuid,reason text) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  UPDATE public.import_jobs j SET status='FAILED',failure=reason,finished_at=now(),lease_token=NULL,lease_until=NULL,version=j.version+1
    WHERE j.tenant_id=job_tenant AND j.id=job AND j.status='RUNNING' AND j.lease_token=token;
  RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION halt_import(uuid,uuid,uuid,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION halt_import(uuid,uuid,uuid,text) TO crm_app;

-- The audit view gains erasures and the other workspace settings.
CREATE OR REPLACE FUNCTION sales_audit(area text,before timestamptz,size integer) RETURNS TABLE(
  id uuid,at timestamptz,operation text,kind text,resource_id uuid,person text,changed_fields text[],detail text,request_id uuid)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  WITH scope AS (SELECT public.workspace_id() AS tenant,coalesce(before,'infinity') AS upto WHERE public.team_manager()), events AS (
    (SELECT 'members' AS source,a.id::text AS key,a.created_at AS at,a.operation,'members' AS kind,a.member_id AS resource,a.actor,a.changed_fields,'' AS detail,a.request_id
      FROM public.audit_log a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='members') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'lead',a.lead_id||a.operation,a.created_at,a.operation,'leads',a.lead_id,a.actor,'{}','',a.request_id
      FROM public.lead_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='leads') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'lifecycle',a.lead_id||':'||a.version,a.created_at,a.operation,'leads',a.lead_id,a.actor,a.changed_fields,'',a.request_id
      FROM public.lead_lifecycle_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='leads') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'qualified',a.lead_id::text,a.qualified_at,'lead.qualified','leads',a.lead_id,a.actor,'{}','',a.request_id
      FROM public.lead_qualification_audit a,scope s WHERE a.tenant_id=s.tenant AND a.qualified_at<=s.upto AND (area IS NULL OR area='leads') ORDER BY a.qualified_at DESC LIMIT size)
    UNION ALL (SELECT 'converted',a.lead_id::text,a.created_at,'lead.converted','leads',a.lead_id,a.actor,'{}','',a.request_id
      FROM public.lead_conversions a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='leads') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'customer',coalesce(a.account_id,a.contact_id)||':'||a.version,a.created_at,
        CASE WHEN a.account_id IS NULL THEN 'contact.' ELSE 'account.' END||a.operation,CASE WHEN a.account_id IS NULL THEN 'contacts' ELSE 'accounts' END,
        coalesce(a.account_id,a.contact_id),a.actor,a.changed_fields,'',a.request_id
      FROM public.customer_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto
        AND (area IS NULL OR area=CASE WHEN a.account_id IS NULL THEN 'contacts' ELSE 'accounts' END) ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'deal',a.deal_id||':'||a.version,a.created_at,'deal.'||a.operation,'deals',a.deal_id,a.actor,'{}','',a.request_id
      FROM public.deal_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='deals') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'access',a.id::text,a.created_at,a.operation,a.kind,a.resource_id,a.actor,'{}',
        concat_ws(' → ',nullif(public.workspace_member(a.previous_member),''),nullif(public.workspace_member(a.next_member),'')),a.request_id
      FROM public.sales_access_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='access') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'fields',a.id::text,a.created_at,a.operation,a.kind,coalesce(a.record_id,a.field_id),a.actor,'{}','',a.request_id
      FROM public.custom_field_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='settings') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'pipeline',a.pipeline_id||':'||a.version,a.created_at,'pipeline.'||a.operation,'pipelines',a.pipeline_id,a.actor,'{}','',a.request_id
      FROM public.pipeline_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='settings') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'workspace',a.version::text,a.created_at,a.operation,'workspace',a.tenant_id,a.actor,'{}',a.previous_zone||' → '||a.next_zone,a.request_id
      FROM public.workspace_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='settings') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'task',a.task_id||':'||a.version,a.created_at,a.operation,'tasks',a.task_id,a.actor,a.changed_fields,
        concat_ws(' → ',nullif(public.workspace_member(a.previous_assignee),''),nullif(public.workspace_member(a.next_assignee),'')),a.request_id
      FROM public.task_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='tasks') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'outreach',a.id::text,a.created_at,CASE a.operation WHEN 'OPTED_OUT' THEN 'outreach.opted_out' ELSE 'outreach.restored' END,
        CASE WHEN a.lead_id IS NULL THEN 'contacts' ELSE 'leads' END,coalesce(a.lead_id,a.contact_id),a.actor,'{}',coalesce(a.channel,''),a.request_id
      FROM public.outreach_events a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='outreach') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'erasure',a.id::text,a.created_at,'person.erased',CASE WHEN cardinality(a.lead_ids)=0 THEN 'contacts' ELSE 'leads' END,
        coalesce(a.lead_ids[1],a.contact_ids[1]),a.actor,'{}',lower(a.cause),a.request_id
      FROM public.erasures a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='data') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'export',a.id::text,a.created_at,'export.created',a.kind,a.id,a.actor,a.columns,a.row_count||' rows',a.request_id
      FROM public.export_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='data') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'import',a.id::text,a.created_at,'import.'||lower(a.status),'leads',a.id,a.actor,'{}',a.imported||' of '||a.total||' rows',a.request_id
      FROM public.import_jobs a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='data') ORDER BY a.created_at DESC LIMIT size)
  )
  -- A stable ID in valid UUID form (version 8, for custom data).
  SELECT overlay(overlay(md5(source||':'||key) PLACING '8' FROM 13 FOR 1) PLACING 'a' FROM 17 FOR 1)::uuid,at,operation,kind,resource,public.workspace_person(actor),changed_fields,detail,request_id FROM events
$$;

-- Lifting an opt-out also finds one that survives as a digest.
CREATE OR REPLACE FUNCTION apply_outreach_event() RETURNS trigger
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
    WHERE s.tenant_id=NEW.tenant_id AND s.kind=k.kind AND s.value_key IN (k.value_key,public.address_digest(k.value_key)) AND s.restored_event IS NULL;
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

-- Replay after a restore --------------------------------------------------------------------------------------------
-- A restored copy can predate erasures, opt-outs and closures. The ledger holds IDs and digests only, is copied off the
-- host with the backups, and is applied before the restored CRM starts. Only the database administrator may use these.
CREATE FUNCTION privacy_ledger() RETURNS TABLE(entry jsonb)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE workspace record;
BEGIN
  RETURN QUERY SELECT jsonb_build_object('type','closed','tenant',c.tenant_id,'until',c.requested_until) FROM public.closed_workspaces c;
  FOR workspace IN SELECT w.tenant_id FROM public.workspaces w LOOP
    PERFORM set_config('crm.tenant',workspace.tenant_id::text,true);
    RETURN QUERY SELECT jsonb_build_object('type','erased','tenant',e.tenant_id,'at',e.created_at,'actor',e.actor,'leads',to_jsonb(e.lead_ids),'contacts',to_jsonb(e.contact_ids))
      FROM public.erasures e WHERE e.tenant_id=workspace.tenant_id;
    RETURN QUERY SELECT jsonb_build_object('type','suppressed','tenant',s.tenant_id,'at',o.created_at,'kind',s.kind,'actor',o.actor,'lead',o.lead_id,'contact',o.contact_id,
        'key',CASE WHEN s.kind IN ('LEAD','CONTACT') OR s.value_key LIKE 'digest:%' THEN s.value_key ELSE public.address_digest(s.value_key) END)
      FROM public.outreach_suppressions s JOIN public.outreach_events o ON o.tenant_id=s.tenant_id AND o.id=s.opted_out_event
      WHERE s.tenant_id=workspace.tenant_id AND s.restored_event IS NULL;
  END LOOP;
  PERFORM set_config('crm.tenant','',true);
END $$;
CREATE FUNCTION replay_privacy(entry jsonb) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  target uuid := (entry->>'tenant')::uuid;
  record_id uuid;
  event uuid;
  changed boolean := false;
BEGIN
  IF NOT EXISTS (SELECT FROM public.workspaces WHERE tenant_id=target) THEN RETURN 'absent'; END IF;
  PERFORM set_config('crm.tenant',target::text,true),set_config('crm.request',gen_random_uuid()::text,true),
    set_config('crm.actor',coalesce(entry->>'actor',(SELECT creator::text FROM public.workspaces WHERE tenant_id=target)),true);
  IF entry->>'type'='closed' THEN
    -- Row triggers need an owner in context. The owner who asked for closure may not exist in the older copy.
    PERFORM set_config('crm.actor',(SELECT actor::text FROM public.members WHERE tenant_id=target AND role='OWNER' AND status='ACTIVE' ORDER BY created_at LIMIT 1),true);
    PERFORM public.purge_workspace(target,(entry->>'until')::timestamptz);
    RETURN 'applied';
  END IF;
  IF NOT EXISTS (SELECT FROM public.identities WHERE id=public.actor_id()) THEN
    PERFORM set_config('crm.actor',(SELECT creator::text FROM public.workspaces WHERE tenant_id=target),true);
  END IF;
  IF entry->>'type'='erased' THEN
    FOR record_id IN SELECT value::uuid FROM jsonb_array_elements_text(entry->'contacts') LOOP
      IF EXISTS (SELECT FROM public.contacts WHERE tenant_id=target AND id=record_id AND erased_at IS NULL) THEN changed := public.erase_records('contacts',record_id,'REPLAY') OR changed; END IF;
    END LOOP;
    FOR record_id IN SELECT value::uuid FROM jsonb_array_elements_text(entry->'leads') LOOP
      IF EXISTS (SELECT FROM public.leads WHERE tenant_id=target AND id=record_id AND erased_at IS NULL) THEN changed := public.erase_records('leads',record_id,'REPLAY') OR changed; END IF;
    END LOOP;
    RETURN CASE WHEN changed THEN 'applied' ELSE 'present' END;
  END IF;
  IF entry->>'type'='suppressed' THEN
    IF EXISTS (SELECT FROM public.outreach_suppressions s WHERE s.tenant_id=target AND s.kind=entry->>'kind' AND s.restored_event IS NULL
        AND entry->>'key' IN (s.value_key,public.address_digest(s.value_key))) THEN RETURN 'present'; END IF;
    -- A suppression needs an event. Use the person's record if the copy has it, or any lead of the workspace if not.
    SELECT id INTO record_id FROM public.leads WHERE tenant_id=target ORDER BY (id::text=entry->>'lead') DESC NULLS LAST,created_at LIMIT 1;
    IF record_id IS NULL THEN RETURN 'absent'; END IF;
    event := gen_random_uuid();
    ALTER TABLE public.outreach_events DISABLE TRIGGER outreach_event_applied;
    INSERT INTO public.outreach_events(tenant_id,id,operation,lead_id,channel,reason,actor,request_id)
      VALUES (target,event,'OPTED_OUT',record_id,'OTHER','Reapplied after a restore',public.actor_id(),gen_random_uuid());
    ALTER TABLE public.outreach_events ENABLE TRIGGER outreach_event_applied;
    INSERT INTO public.outreach_suppressions(tenant_id,kind,value_key,opted_out_event) VALUES (target,entry->>'kind',entry->>'key',event);
    RETURN 'applied';
  END IF;
  RAISE EXCEPTION 'Unknown ledger entry' USING ERRCODE='22023';
END $$;
REVOKE ALL ON FUNCTION privacy_ledger(),replay_privacy(jsonb) FROM PUBLIC;
