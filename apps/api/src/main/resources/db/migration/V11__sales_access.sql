CREATE TABLE sales_teams (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  name varchar(80) NOT NULL CHECK (length(btrim(name))>0),
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  PRIMARY KEY (tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key)
);
CREATE UNIQUE INDEX sales_team_name ON sales_teams(tenant_id,lower(name));
CREATE TABLE sales_team_members (
  tenant_id uuid NOT NULL,
  team_id uuid NOT NULL,
  member_id uuid NOT NULL,
  PRIMARY KEY (tenant_id,team_id,member_id),
  FOREIGN KEY (tenant_id,team_id) REFERENCES sales_teams(tenant_id,id),
  FOREIGN KEY (tenant_id,member_id) REFERENCES members(tenant_id,id)
);
CREATE INDEX sales_team_lookup ON sales_team_members(tenant_id,member_id,team_id);

-- Generated references enforce the appropriate composite FK even for direct SQL writes.
CREATE TABLE record_shares (
  tenant_id uuid NOT NULL,
  kind text NOT NULL CHECK (kind IN ('leads','accounts','contacts')),
  record_id uuid NOT NULL,
  member_id uuid NOT NULL,
  lead_id uuid GENERATED ALWAYS AS (CASE WHEN kind='leads' THEN record_id END) STORED,
  account_id uuid GENERATED ALWAYS AS (CASE WHEN kind='accounts' THEN record_id END) STORED,
  contact_id uuid GENERATED ALWAYS AS (CASE WHEN kind='contacts' THEN record_id END) STORED,
  PRIMARY KEY (tenant_id,kind,record_id,member_id),
  FOREIGN KEY (tenant_id,member_id) REFERENCES members(tenant_id,id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id)
);
CREATE INDEX sales_shares_member ON record_shares(tenant_id,member_id,kind,record_id);

CREATE TABLE sales_access_audit (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  kind text NOT NULL,
  resource_id uuid NOT NULL,
  operation text NOT NULL,
  previous_member uuid,
  next_member uuid,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,previous_member) REFERENCES members(tenant_id,id),
  FOREIGN KEY (tenant_id,next_member) REFERENCES members(tenant_id,id)
);
CREATE INDEX sales_access_history ON sales_access_audit(tenant_id,kind,resource_id,created_at);
ALTER TABLE sales_access_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_access_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY append_access_event ON sales_access_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id() AND team_manager());

DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['sales_teams','sales_team_members','record_shares'] LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY',rel);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY',rel);
    EXECUTE format('CREATE POLICY sales_admin ON %I TO crm_app
      USING (tenant_id=workspace_id() AND team_manager())
      WITH CHECK (tenant_id=workspace_id() AND team_manager())',rel);
    EXECUTE format('CREATE POLICY access_lookup ON %I FOR SELECT TO crm_migrator
      USING (tenant_id=workspace_id())',rel);
  END LOOP;
END $$;
CREATE POLICY team_creator ON sales_teams AS RESTRICTIVE FOR INSERT TO crm_app
  WITH CHECK (created_by=actor_id());
GRANT SELECT, INSERT (tenant_id,name,created_by,request_key,fingerprint), UPDATE (name,version)
  ON sales_teams TO crm_app;
GRANT SELECT,INSERT,DELETE ON sales_team_members,record_shares TO crm_app;

CREATE FUNCTION sales_granted(resource_kind text, resource uuid, record_owner uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (
    SELECT FROM public.members caller
    WHERE caller.tenant_id=public.workspace_id() AND caller.actor=public.actor_id()
      AND caller.status='ACTIVE' AND caller.role IN ('MANAGER','REP')
      AND (EXISTS (
        SELECT FROM public.record_shares s
        WHERE s.tenant_id=caller.tenant_id AND s.kind=resource_kind
          AND s.record_id=resource AND s.member_id=caller.id
      ) OR (caller.role='MANAGER' AND EXISTS (
        SELECT FROM public.sales_team_members mine
        JOIN public.sales_team_members peer USING (tenant_id,team_id)
        JOIN public.members active ON active.tenant_id=peer.tenant_id AND active.id=peer.member_id
        WHERE mine.tenant_id=caller.tenant_id AND mine.member_id=caller.id
          AND peer.member_id=record_owner AND active.status='ACTIVE'
      )))
  )
$$;
REVOKE ALL ON FUNCTION sales_granted(text,uuid,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION sales_granted(text,uuid,uuid) TO crm_app;

-- Owner changes are column grants. Independently authorize them before any row update.
CREATE FUNCTION audit_sales_access() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  event_kind text := TG_TABLE_NAME;
  event_id uuid;
  event_name text;
  prior uuid;
  target uuid;
  scope_id uuid;
BEGIN
  IF TG_OP='DELETE' THEN scope_id:=OLD.tenant_id; ELSE scope_id:=NEW.tenant_id; END IF;
  IF scope_id IS DISTINCT FROM public.workspace_id() OR NOT public.team_manager() THEN
    RAISE EXCEPTION 'Sales administration denied' USING ERRCODE='42501';
  END IF;
  IF TG_TABLE_NAME='sales_teams' THEN
    IF TG_OP='UPDATE' AND NEW.version<>OLD.version+1 THEN
      RAISE EXCEPTION 'Invalid team version' USING ERRCODE='23514';
    END IF;
    event_id:=NEW.id;
    event_name:=CASE WHEN TG_OP='INSERT' THEN 'team.created' ELSE 'team.edited' END;
  ELSIF TG_TABLE_NAME IN ('sales_team_members','record_shares') THEN
    IF TG_OP='DELETE' THEN prior:=OLD.member_id; ELSE target:=NEW.member_id; END IF;
    IF TG_TABLE_NAME='sales_team_members' THEN
      event_id:=CASE WHEN TG_OP='DELETE' THEN OLD.team_id ELSE NEW.team_id END;
      event_name:=CASE WHEN TG_OP='DELETE' THEN 'team.removed' ELSE 'team.added' END;
    ELSE
      event_kind:=CASE WHEN TG_OP='DELETE' THEN OLD.kind ELSE NEW.kind END;
      event_id:=CASE WHEN TG_OP='DELETE' THEN OLD.record_id ELSE NEW.record_id END;
      event_name:=CASE WHEN TG_OP='DELETE' THEN 'share.revoked' ELSE 'share.granted' END;
    END IF;
  ELSE
    event_id:=NEW.id;
    prior:=OLD.owner_id;
    target:=NEW.owner_id;
    event_name:='owner.changed';
    IF NEW.archived_at IS NOT NULL THEN
      RAISE EXCEPTION 'Cannot reassign archived records' USING ERRCODE='23514';
    END IF;
  END IF;
  IF target IS NOT NULL AND NOT EXISTS (
    SELECT FROM public.members WHERE tenant_id=scope_id AND id=target AND status='ACTIVE'
      AND role IN ('OWNER','ADMIN','MANAGER','REP')
  ) THEN
    RAISE EXCEPTION 'Invalid sales member' USING ERRCODE='23514';
  END IF;
  INSERT INTO public.sales_access_audit
    (tenant_id,actor,request_id,kind,resource_id,operation,previous_member,next_member)
    VALUES (scope_id,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid,
            event_kind,event_id,event_name,prior,target);
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION audit_sales_access() FROM PUBLIC;
CREATE TRIGGER sales_team_event AFTER INSERT OR UPDATE ON sales_teams
  FOR EACH ROW EXECUTE FUNCTION audit_sales_access();
CREATE TRIGGER sales_membership_event AFTER INSERT OR DELETE ON sales_team_members
  FOR EACH ROW EXECUTE FUNCTION audit_sales_access();
CREATE TRIGGER sales_share_event AFTER INSERT OR DELETE ON record_shares
  FOR EACH ROW EXECUTE FUNCTION audit_sales_access();

DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['leads','accounts','contacts'] LOOP
    EXECUTE format('GRANT UPDATE (owner_id) ON %I TO crm_app',rel);
    EXECUTE format('CREATE TRIGGER sales_owner_event AFTER UPDATE OF owner_id ON %I
      FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id)
      EXECUTE FUNCTION audit_sales_access()',rel);
    EXECUTE format('CREATE POLICY shared_read ON %I FOR SELECT TO crm_app USING
      (tenant_id=workspace_id() AND sales_granted(%L,id,owner_id))',rel,rel);
    EXECUTE format('CREATE POLICY shared_edit ON %I FOR UPDATE TO crm_app USING
      (tenant_id=workspace_id() AND archived_at IS NULL %s AND sales_granted(%L,id,owner_id))
      WITH CHECK (tenant_id=workspace_id() AND sales_granted(%L,id,owner_id))',
      rel,CASE WHEN rel='leads' THEN 'AND merged_at IS NULL' ELSE '' END,rel,rel);
  END LOOP;
END $$;
