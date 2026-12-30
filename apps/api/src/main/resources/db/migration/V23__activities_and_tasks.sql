-- Notes, calls and meetings are append-only, so every entry keeps its author and time. Correct one by adding another.
CREATE TABLE activities (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  kind text NOT NULL CHECK (kind IN ('leads','accounts','contacts','deals')),
  record_id uuid NOT NULL,
  lead_id uuid GENERATED ALWAYS AS (CASE WHEN kind='leads' THEN record_id END) STORED,
  account_id uuid GENERATED ALWAYS AS (CASE WHEN kind='accounts' THEN record_id END) STORED,
  contact_id uuid GENERATED ALWAYS AS (CASE WHEN kind='contacts' THEN record_id END) STORED,
  deal_id uuid GENERATED ALWAYS AS (CASE WHEN kind='deals' THEN record_id END) STORED,
  type text NOT NULL CHECK (type IN ('NOTE','CALL','MEETING')),
  subject varchar(160) NOT NULL CHECK (btrim(subject)<>''),
  body varchar(4000) NOT NULL DEFAULT '',
  occurred_at timestamptz NOT NULL,
  actor uuid NOT NULL REFERENCES identities,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  request_key uuid NOT NULL,
  request_id uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  PRIMARY KEY (tenant_id,id),
  UNIQUE (tenant_id,actor,request_key),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id),
  FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id),
  CHECK (occurred_at<=created_at+interval '5 minutes')
);
CREATE INDEX activity_timeline ON activities(tenant_id,kind,record_id,occurred_at DESC,id DESC);
ALTER TABLE activities ENABLE ROW LEVEL SECURITY;
ALTER TABLE activities FORCE ROW LEVEL SECURITY;
CREATE POLICY activity_read ON activities FOR SELECT TO crm_app USING (
  tenant_id=workspace_id() AND (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP')
  AND field_record_visible(kind,record_id,false));
CREATE POLICY activity_add ON activities FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND actor=actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
  AND field_record_visible(kind,record_id,false));
GRANT SELECT, INSERT (tenant_id,kind,record_id,type,subject,body,occurred_at,actor,request_key,request_id,fingerprint)
  ON activities TO crm_app;

-- Records that share one history through conversion, merge or account membership. IDs only. The read policy above
-- still hides every entry on a record the caller cannot see.
CREATE POLICY timeline_lookup ON lead_conversions FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE POLICY timeline_lookup ON deals FOR SELECT TO crm_migrator USING (tenant_id=workspace_id());
CREATE FUNCTION timeline_records(record_kind text, record_key uuid) RETURNS TABLE(kind text, id uuid)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  WITH linked AS (
    SELECT record_kind AS kind,record_key AS id
    UNION SELECT 'contacts',c.id FROM public.contacts c
      WHERE record_kind='accounts' AND c.tenant_id=public.workspace_id() AND c.account_id=record_key
    UNION SELECT 'deals',d.id FROM public.deals d WHERE d.tenant_id=public.workspace_id() AND (
      (record_kind='accounts' AND d.account_id=record_key) OR (record_kind='contacts' AND d.contact_id=record_key))
    UNION SELECT 'deals',c.deal_id FROM public.lead_conversions c
      WHERE record_kind='leads' AND c.tenant_id=public.workspace_id() AND c.lead_id=record_key
  ), sources AS (
    SELECT kind,id FROM linked
    UNION SELECT 'leads',c.lead_id FROM public.lead_conversions c JOIN linked l
      ON (l.kind='deals' AND l.id=c.deal_id) OR (l.kind='contacts' AND l.id=c.contact_id)
      WHERE c.tenant_id=public.workspace_id()
  )
  SELECT kind,id FROM sources
  UNION SELECT 'leads',m.source_id FROM public.lead_merges m JOIN sources s ON s.kind='leads' AND s.id=m.survivor_id
    WHERE m.tenant_id=public.workspace_id()
$$;
REVOKE ALL ON FUNCTION timeline_records(text,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION timeline_records(text,uuid) TO crm_app;

CREATE TABLE tasks (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  title varchar(160) NOT NULL CHECK (btrim(title)<>''),
  details varchar(2000) NOT NULL DEFAULT '',
  type text NOT NULL CHECK (type IN ('CALL','EMAIL','MEETING','TODO')),
  priority text NOT NULL CHECK (priority IN ('LOW','NORMAL','HIGH')),
  due_date date NOT NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','DONE','CANCELLED')),
  assignee_id uuid NOT NULL,
  kind text CHECK (kind IN ('leads','accounts','contacts','deals')),
  record_id uuid,
  lead_id uuid GENERATED ALWAYS AS (CASE WHEN kind='leads' THEN record_id END) STORED,
  account_id uuid GENERATED ALWAYS AS (CASE WHEN kind='accounts' THEN record_id END) STORED,
  contact_id uuid GENERATED ALWAYS AS (CASE WHEN kind='contacts' THEN record_id END) STORED,
  deal_id uuid GENERATED ALWAYS AS (CASE WHEN kind='deals' THEN record_id END) STORED,
  created_by uuid NOT NULL REFERENCES identities,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  completed_at timestamptz,
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  PRIMARY KEY (tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key),
  FOREIGN KEY (tenant_id,assignee_id) REFERENCES members(tenant_id,id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id),
  FOREIGN KEY (tenant_id,deal_id) REFERENCES deals(tenant_id,id),
  CHECK ((kind IS NULL)=(record_id IS NULL)),
  CHECK ((status='DONE')=(completed_at IS NOT NULL))
);
CREATE INDEX task_queue ON tasks(tenant_id,status,due_date,id);
CREATE INDEX task_assignee ON tasks(tenant_id,assignee_id,status,due_date,id);
CREATE INDEX task_record ON tasks(tenant_id,kind,record_id) WHERE record_id IS NOT NULL;
ALTER TABLE tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE tasks FORCE ROW LEVEL SECURITY;

-- Owners and admins assign anyone in sales, managers their team and themselves, representatives only themselves.
CREATE FUNCTION assignable_members() RETURNS SETOF uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT m.id FROM public.members m WHERE m.tenant_id=public.workspace_id() AND m.status='ACTIVE'
    AND m.role IN ('OWNER','ADMIN','MANAGER','REP') AND (
      (m.actor=public.actor_id()) OR public.team_manager() OR m.id IN (SELECT public.granted_owners()))
    AND public.lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
$$;
CREATE FUNCTION task_people() RETURNS TABLE(id uuid, email text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT m.id,m.email::text FROM public.members m
  WHERE m.tenant_id=public.workspace_id() AND m.id IN (SELECT public.assignable_members())
$$;
REVOKE ALL ON FUNCTION assignable_members(),task_people() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION assignable_members(),task_people() TO crm_app;

CREATE POLICY task_read ON tasks FOR SELECT TO crm_app USING (
  tenant_id=workspace_id() AND (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP') AND (
    (SELECT team_manager()) OR created_by=actor_id()
    OR assignee_id=(SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE')
    OR assignee_id IN (SELECT granted_owners())));
CREATE POLICY task_add ON tasks FOR INSERT TO crm_app WITH CHECK (
  tenant_id=workspace_id() AND created_by=actor_id() AND assignee_id IN (SELECT assignable_members())
  AND (record_id IS NULL OR field_record_visible(kind,record_id,false)));
CREATE POLICY task_edit ON tasks FOR UPDATE TO crm_app
  USING (tenant_id=workspace_id() AND (SELECT lead_role()) IN ('OWNER','ADMIN','MANAGER','REP') AND (
    (SELECT team_manager()) OR created_by=actor_id()
    OR assignee_id=(SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE')
    OR assignee_id IN (SELECT granted_owners())))
  WITH CHECK (tenant_id=workspace_id());
GRANT SELECT, INSERT (tenant_id,title,details,type,priority,due_date,assignee_id,kind,record_id,created_by,request_key,fingerprint),
  UPDATE (title,details,type,priority,due_date,status,assignee_id,completed_at,version) ON tasks TO crm_app;

CREATE TABLE task_audit (
  tenant_id uuid NOT NULL,
  task_id uuid NOT NULL,
  version bigint NOT NULL,
  operation text NOT NULL CHECK (operation IN ('task.created','task.edited','task.reassigned','task.completed','task.reopened','task.cancelled')),
  changed_fields text[] NOT NULL,
  previous_assignee uuid,
  next_assignee uuid,
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,task_id,version),
  FOREIGN KEY (tenant_id,task_id) REFERENCES tasks(tenant_id,id),
  FOREIGN KEY (tenant_id,previous_assignee) REFERENCES members(tenant_id,id),
  FOREIGN KEY (tenant_id,next_assignee) REFERENCES members(tenant_id,id)
);
ALTER TABLE task_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE task_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY task_audit_append ON task_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());
CREATE FUNCTION record_task_change() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  fields text[] := '{}';
  prior uuid;
  target uuid;
  event text := 'task.created';
BEGIN
  IF TG_OP='INSERT' THEN
    target := NEW.assignee_id;
  ELSE
    IF NEW.version<>OLD.version+1 THEN RAISE EXCEPTION 'Invalid task version' USING ERRCODE='23514'; END IF;
    SELECT coalesce(array_agg(f ORDER BY f),'{}') INTO fields
      FROM unnest(ARRAY['title','details','type','priority','due_date','status','assignee_id']) f
      WHERE (to_jsonb(NEW)->f) IS DISTINCT FROM (to_jsonb(OLD)->f);
    event := CASE WHEN NEW.status<>OLD.status THEN
        CASE NEW.status WHEN 'DONE' THEN 'task.completed' WHEN 'CANCELLED' THEN 'task.cancelled' ELSE 'task.reopened' END
      WHEN NEW.assignee_id<>OLD.assignee_id THEN 'task.reassigned' ELSE 'task.edited' END;
    IF NEW.assignee_id<>OLD.assignee_id THEN
      -- An unchanged assignee may since have left. A new one must be someone this caller can assign.
      IF NEW.assignee_id NOT IN (SELECT public.assignable_members()) THEN
        RAISE EXCEPTION 'Task assignment denied' USING ERRCODE='42501';
      END IF;
      prior := OLD.assignee_id; target := NEW.assignee_id;
    END IF;
  END IF;
  INSERT INTO public.task_audit(tenant_id,task_id,version,operation,changed_fields,previous_assignee,next_assignee,actor,request_id)
  VALUES (NEW.tenant_id,NEW.id,NEW.version,event,fields,prior,target,public.actor_id(),
          nullif(current_setting('crm.request',true),'')::uuid);
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION record_task_change() FROM PUBLIC;
CREATE TRIGGER task_changed AFTER INSERT OR UPDATE ON tasks FOR EACH ROW EXECUTE FUNCTION record_task_change();

-- Colleagues may see who wrote an entry they can already read. Members keep their address after they leave.
CREATE FUNCTION workspace_person(person uuid) RETURNS text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT coalesce((SELECT m.email::text FROM public.members m WHERE m.tenant_id=public.workspace_id() AND m.actor=person
    ORDER BY (m.status='ACTIVE') DESC,m.created_at DESC LIMIT 1),'') WHERE public.lead_role() IS NOT NULL
$$;
CREATE FUNCTION workspace_member(member uuid) RETURNS text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT coalesce((SELECT m.email::text FROM public.members m WHERE m.tenant_id=public.workspace_id() AND m.id=member),'')
  WHERE public.lead_role() IS NOT NULL
$$;
REVOKE ALL ON FUNCTION workspace_person(uuid),workspace_member(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION workspace_person(uuid),workspace_member(uuid) TO crm_app;
