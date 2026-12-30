CREATE TABLE import_jobs (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  request_id uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  file_name varchar(120) NOT NULL CHECK (btrim(file_name)<>''),
  headers text[] NOT NULL CHECK (cardinality(headers) BETWEEN 1 AND 50),
  status text NOT NULL DEFAULT 'UPLOADED' CHECK (status IN ('UPLOADED','CHECKED','QUEUED','RUNNING','DONE','FAILED','CANCELLED')),
  mapping jsonb NOT NULL DEFAULT '{}',
  total integer NOT NULL CHECK (total BETWEEN 1 AND 10000),
  valid integer NOT NULL DEFAULT 0,
  invalid integer NOT NULL DEFAULT 0,
  duplicates integer NOT NULL DEFAULT 0,
  opted_out integer NOT NULL DEFAULT 0,
  imported integer NOT NULL DEFAULT 0,
  rejected integer NOT NULL DEFAULT 0,
  failure text NOT NULL DEFAULT '' CHECK (failure IN ('','ACCESS_LOST','TIMED_OUT')),
  attempts integer NOT NULL DEFAULT 0,
  lease_token uuid,
  lease_until timestamptz,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  started_at timestamptz,
  finished_at timestamptz,
  version bigint NOT NULL DEFAULT 1,
  PRIMARY KEY (tenant_id,id),
  UNIQUE (tenant_id,actor,request_key)
);
CREATE INDEX import_queue ON import_jobs(created_at) WHERE status IN ('QUEUED','RUNNING');
CREATE INDEX import_history ON import_jobs(tenant_id,created_at DESC);
CREATE TABLE import_rows (
  tenant_id uuid NOT NULL,
  job_id uuid NOT NULL,
  row_number integer NOT NULL CHECK (row_number>0),
  cells text[],
  state text NOT NULL DEFAULT 'NEW' CHECK (state IN ('NEW','VALID','INVALID','DUPLICATE','SKIPPED','IMPORTED','REJECTED')),
  field text NOT NULL DEFAULT '',
  message text NOT NULL DEFAULT '',
  lead_id uuid,
  PRIMARY KEY (tenant_id,job_id,row_number),
  FOREIGN KEY (tenant_id,job_id) REFERENCES import_jobs(tenant_id,id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  CHECK ((state='IMPORTED')=(lead_id IS NOT NULL))
);
CREATE INDEX import_row_state ON import_rows(tenant_id,job_id,state,row_number);
ALTER TABLE import_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE import_jobs FORCE ROW LEVEL SECURITY;
ALTER TABLE import_rows ENABLE ROW LEVEL SECURITY;
ALTER TABLE import_rows FORCE ROW LEVEL SECURITY;
-- A file belongs to the person who uploaded it. Administrators see the totals in the audit view, not the contents.
CREATE POLICY import_owner ON import_jobs TO crm_app USING (
  tenant_id=workspace_id() AND actor=actor_id() AND (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP'));
CREATE POLICY import_row_owner ON import_rows TO crm_app USING (
  tenant_id=workspace_id() AND job_id IN (SELECT id FROM import_jobs WHERE tenant_id=workspace_id()));
GRANT SELECT, INSERT (tenant_id,actor,request_key,request_id,fingerprint,file_name,headers,total),
  UPDATE (status,mapping,valid,invalid,duplicates,opted_out,imported,rejected,failure,attempts,lease_token,lease_until,started_at,finished_at,version)
  ON import_jobs TO crm_app;
GRANT SELECT, INSERT (tenant_id,job_id,row_number,cells), UPDATE (cells,state,field,message,lead_id) ON import_rows TO crm_app;
CREATE POLICY import_worker ON import_jobs TO crm_migrator USING (true);
CREATE POLICY import_row_worker ON import_rows TO crm_migrator USING (true);

CREATE FUNCTION claim_import(lease_seconds integer)
RETURNS TABLE(tenant_id uuid,id uuid,issuer text,subject text,email text,lease_token uuid)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
#variable_conflict use_column
DECLARE
  picked public.import_jobs%ROWTYPE;
  token uuid := gen_random_uuid();
BEGIN
  IF lease_seconds IS NULL OR lease_seconds NOT BETWEEN 1 AND 3600 THEN RAISE EXCEPTION 'Invalid lease' USING ERRCODE='22023'; END IF;
  UPDATE public.import_jobs j SET status='FAILED',failure='TIMED_OUT',finished_at=now(),lease_token=NULL,lease_until=NULL,version=version+1
    FROM (SELECT x.tenant_id,x.id FROM public.import_jobs x WHERE x.status='RUNNING' AND x.attempts>=5 AND x.lease_until<=now()
          FOR UPDATE SKIP LOCKED) dead WHERE j.tenant_id=dead.tenant_id AND j.id=dead.id;
  -- Uploaded contents are kept for thirty days after a job ends, so mistakes can be corrected, and then removed.
  UPDATE public.import_rows r SET cells=NULL FROM public.import_jobs j
    WHERE j.tenant_id=r.tenant_id AND j.id=r.job_id AND r.cells IS NOT NULL
      AND coalesce(j.finished_at,j.created_at)<now()-interval '30 days' AND j.status NOT IN ('QUEUED','RUNNING');
  SELECT j.* INTO picked FROM public.import_jobs j
    WHERE j.status='QUEUED' OR (j.status='RUNNING' AND j.lease_until<=now())
    ORDER BY j.created_at LIMIT 1 FOR UPDATE SKIP LOCKED;
  IF NOT FOUND THEN RETURN; END IF;
  UPDATE public.import_jobs j SET status='RUNNING',attempts=j.attempts+1,started_at=coalesce(j.started_at,now()),
      lease_token=token,lease_until=now()+make_interval(secs=>lease_seconds),version=j.version+1
    WHERE j.tenant_id=picked.tenant_id AND j.id=picked.id;
  RETURN QUERY SELECT picked.tenant_id,picked.id,i.issuer,i.subject,
      coalesce((SELECT m.email::text FROM public.members m WHERE m.tenant_id=picked.tenant_id AND m.actor=picked.actor AND m.status='ACTIVE'),''),token
    FROM public.identities i WHERE i.id=picked.actor;
END $$;
CREATE FUNCTION stop_import(job_tenant uuid,job uuid,token uuid) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  UPDATE public.import_jobs j SET status='FAILED',failure='ACCESS_LOST',finished_at=now(),lease_token=NULL,lease_until=NULL,version=j.version+1
    WHERE j.tenant_id=job_tenant AND j.id=job AND j.status='RUNNING' AND j.lease_token=token;
  RETURN FOUND;
END $$;
-- Tells an importer which of the addresses in their own file have opted out. Nothing else is revealed.
CREATE FUNCTION suppressed_addresses(emails text[],phones text[]) RETURNS SETOF text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT s.value_key::text FROM public.outreach_suppressions s WHERE s.tenant_id=public.workspace_id() AND s.restored_event IS NULL
    AND public.lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
    AND ((s.kind='EMAIL' AND s.value_key=ANY(emails)) OR (s.kind='PHONE' AND s.value_key=ANY(phones)))
$$;
REVOKE ALL ON FUNCTION claim_import(integer),stop_import(uuid,uuid,uuid),suppressed_addresses(text[],text[]) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION claim_import(integer),stop_import(uuid,uuid,uuid),suppressed_addresses(text[],text[]) TO crm_app;

CREATE TABLE export_audit (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid NOT NULL REFERENCES identities,
  kind text NOT NULL CHECK (kind IN ('leads','accounts','contacts','deals')),
  state text NOT NULL,
  columns text[] NOT NULL,
  row_count integer NOT NULL,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,id)
);
ALTER TABLE export_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE export_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY export_append ON export_audit FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND actor=actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER'));
GRANT INSERT (tenant_id,actor,kind,state,columns,row_count,request_id) ON export_audit TO crm_app;

DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['audit_log','lead_audit','lead_lifecycle_audit','lead_qualification_audit','customer_audit','sales_access_audit',
      'custom_field_audit','pipeline_audit','deal_audit','workspace_audit','task_audit','outreach_events','export_audit'] LOOP
    EXECUTE format('CREATE POLICY audit_reader ON %I FOR SELECT TO crm_migrator USING (tenant_id=workspace_id())',rel);
    IF rel NOT IN ('audit_log','lead_qualification_audit') THEN
      EXECUTE format('CREATE INDEX %I ON %I(tenant_id,created_at DESC)',rel||'_recent',rel);
    END IF;
  END LOOP;
END $$;

-- One read-only view of every audit source for owners and admins. It returns field names, never field values.
CREATE FUNCTION sales_audit(area text,before timestamptz,size integer) RETURNS TABLE(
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
    UNION ALL (SELECT 'workspace',a.version::text,a.created_at,'workspace.time_zone','workspace',a.tenant_id,a.actor,ARRAY['timeZone'],a.previous_zone||' → '||a.next_zone,a.request_id
      FROM public.workspace_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='settings') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'task',a.task_id||':'||a.version,a.created_at,a.operation,'tasks',a.task_id,a.actor,a.changed_fields,
        concat_ws(' → ',nullif(public.workspace_member(a.previous_assignee),''),nullif(public.workspace_member(a.next_assignee),'')),a.request_id
      FROM public.task_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='tasks') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'outreach',a.id::text,a.created_at,CASE a.operation WHEN 'OPTED_OUT' THEN 'outreach.opted_out' ELSE 'outreach.restored' END,
        CASE WHEN a.lead_id IS NULL THEN 'contacts' ELSE 'leads' END,coalesce(a.lead_id,a.contact_id),a.actor,'{}',coalesce(a.channel,''),a.request_id
      FROM public.outreach_events a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='outreach') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'export',a.id::text,a.created_at,'export.created',a.kind,a.id,a.actor,a.columns,a.row_count||' rows',a.request_id
      FROM public.export_audit a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='data') ORDER BY a.created_at DESC LIMIT size)
    UNION ALL (SELECT 'import',a.id::text,a.created_at,'import.'||lower(a.status),'leads',a.id,a.actor,'{}',a.imported||' of '||a.total||' rows',a.request_id
      FROM public.import_jobs a,scope s WHERE a.tenant_id=s.tenant AND a.created_at<=s.upto AND (area IS NULL OR area='data') ORDER BY a.created_at DESC LIMIT size)
  )
  -- A stable ID in valid UUID form (version 8, for custom data).
  SELECT overlay(overlay(md5(source||':'||key) PLACING '8' FROM 13 FOR 1) PLACING 'a' FROM 17 FOR 1)::uuid,at,operation,kind,resource,public.workspace_person(actor),changed_fields,detail,request_id FROM events
$$;
REVOKE ALL ON FUNCTION sales_audit(text,timestamptz,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION sales_audit(text,timestamptz,integer) TO crm_app;
