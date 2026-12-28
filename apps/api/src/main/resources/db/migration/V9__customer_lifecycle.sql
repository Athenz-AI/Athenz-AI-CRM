CREATE TABLE accounts (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  owner_id uuid,
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  name varchar(120) NOT NULL CHECK (length(btrim(name))>0),
  domain varchar(254) NOT NULL,
  domain_key varchar(253) NOT NULL,
  industry varchar(120) NOT NULL,
  location varchar(160) NOT NULL,
  service_fit varchar(500) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  archived_at timestamptz,
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,owner_id) REFERENCES members(tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key)
);

CREATE TABLE contacts (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  owner_id uuid,
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  account_id uuid,
  name varchar(120) NOT NULL CHECK (length(btrim(name))>0),
  email varchar(254) NOT NULL,
  email_key varchar(254) NOT NULL,
  phone varchar(40) NOT NULL,
  phone_key varchar(16) NOT NULL,
  provenance varchar(500) NOT NULL CHECK (length(btrim(provenance))>0),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  archived_at timestamptz,
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  PRIMARY KEY (tenant_id,id),
  FOREIGN KEY (tenant_id,owner_id) REFERENCES members(tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  UNIQUE (tenant_id,created_by,request_key)
);

CREATE INDEX accounts_domain ON accounts(tenant_id,domain_key) WHERE domain_key<>'';
CREATE INDEX contacts_account ON contacts(tenant_id,account_id);
CREATE INDEX contacts_email ON contacts(tenant_id,email_key) WHERE email_key<>'';
CREATE INDEX contacts_phone ON contacts(tenant_id,phone_key) WHERE phone_key<>'';

-- Keep customer records on the same ownership boundary as manual leads.
DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['accounts','contacts'] LOOP
    EXECUTE format('CREATE INDEX %I ON %I(tenant_id,created_at DESC,id DESC)',rel||'_order',rel);
    EXECUTE format('CREATE INDEX %I ON %I(tenant_id,owner_id,created_at DESC,id DESC)',rel||'_owner',rel);
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY',rel);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY',rel);
    EXECUTE format('CREATE POLICY customer_visible ON %I FOR SELECT TO crm_app USING (
      tenant_id=workspace_id() AND ((SELECT team_manager()) OR (
        (SELECT lead_role()) IN (''MANAGER'',''REP'') AND owner_id IN (
          SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status=''ACTIVE''
        )
      ))
    )',rel);
    EXECUTE format('CREATE POLICY customer_edit ON %I FOR UPDATE TO crm_app USING (
      tenant_id=workspace_id() AND ((SELECT team_manager()) OR (
        (SELECT lead_role()) IN (''MANAGER'',''REP'') AND owner_id IN (
          SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status=''ACTIVE''
        )
      ))
    )',rel);
    EXECUTE format('CREATE POLICY customer_create ON %I FOR INSERT TO crm_app WITH CHECK (
      tenant_id=workspace_id() AND created_by=actor_id() AND
      (SELECT lead_role()) IN (''OWNER'',''ADMIN'',''MANAGER'',''REP'') AND (
        (owner_id IS NULL AND (SELECT team_manager())) OR owner_id IN (
          SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status=''ACTIVE''
        )
      )
    )',rel);
    EXECUTE format('GRANT SELECT ON %I TO crm_app',rel);
  END LOOP;
END
$$;

GRANT INSERT (tenant_id,owner_id,created_by,request_key,fingerprint,name,domain,domain_key,industry,location,service_fit)
  ON accounts TO crm_app;
GRANT INSERT (tenant_id,owner_id,created_by,request_key,fingerprint,account_id,name,email,email_key,phone,phone_key,provenance)
  ON contacts TO crm_app;
GRANT UPDATE (name,domain,domain_key,industry,location,service_fit,version,archived_at) ON accounts TO crm_app;
GRANT UPDATE (account_id,name,email,email_key,phone,phone_key,provenance,version,archived_at) ON contacts TO crm_app;

CREATE TABLE customer_audit (
  tenant_id uuid NOT NULL,
  account_id uuid,
  contact_id uuid,
  version bigint NOT NULL,
  operation text NOT NULL CHECK (operation IN ('created','edited','archived')),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  changed_fields text[] NOT NULL CHECK (cardinality(changed_fields)>0),
  UNIQUE NULLS NOT DISTINCT (tenant_id,account_id,contact_id,version),
  CHECK ((account_id IS NULL) <> (contact_id IS NULL)),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id)
);
ALTER TABLE customer_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY customer_audit_append ON customer_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());

CREATE FUNCTION record_customer_change() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE change_kind text;
DECLARE changes text[];
DECLARE before_data jsonb;
DECLARE after_data jsonb := to_jsonb(NEW);
BEGIN
  IF TG_OP='INSERT' THEN
    change_kind := 'created';
    before_data := '{}'::jsonb;
  ELSE
    IF OLD.archived_at IS NOT NULL OR NEW.version<>OLD.version+1 THEN
      RAISE EXCEPTION 'Customer version or archive state is invalid' USING ERRCODE='23514';
    END IF;
    change_kind := CASE WHEN NEW.archived_at IS NOT NULL THEN 'archived' ELSE 'edited' END;
    before_data := to_jsonb(OLD);
    IF change_kind='archived' AND
       (after_data-ARRAY['archived_at','version']) IS DISTINCT FROM (before_data-ARRAY['archived_at','version']) THEN
      RAISE EXCEPTION 'Archive cannot edit the customer profile' USING ERRCODE='23514';
    END IF;
  END IF;

  SELECT array_agg(candidate ORDER BY candidate) INTO changes
  FROM unnest(ARRAY['account_id','archived_at','domain','email','industry','location',
                    'name','owner_id','phone','provenance','service_fit','version']) AS fields(candidate)
  WHERE (after_data->candidate) IS DISTINCT FROM (before_data->candidate);
  INSERT INTO public.customer_audit(tenant_id,account_id,contact_id,version,operation,actor,request_id,changed_fields)
  VALUES (NEW.tenant_id,CASE WHEN TG_TABLE_NAME='accounts' THEN NEW.id END,
          CASE WHEN TG_TABLE_NAME='contacts' THEN NEW.id END,NEW.version,change_kind,public.actor_id(),
          nullif(current_setting('crm.request',true),'')::uuid,changes);
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION record_customer_change() FROM PUBLIC;
CREATE TRIGGER account_changed AFTER INSERT OR UPDATE ON accounts FOR EACH ROW EXECUTE FUNCTION record_customer_change();
CREATE TRIGGER contact_changed AFTER INSERT OR UPDATE ON contacts FOR EACH ROW EXECUTE FUNCTION record_customer_change();

CREATE FUNCTION check_contact_account() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF NEW.account_id IS NULL THEN RETURN NEW; END IF;
  IF TG_OP='UPDATE' AND NEW.account_id IS NOT DISTINCT FROM OLD.account_id THEN RETURN NEW; END IF;
  IF NOT EXISTS (
    SELECT FROM public.accounts WHERE tenant_id=NEW.tenant_id AND id=NEW.account_id
      AND archived_at IS NULL FOR SHARE
  ) THEN
    RAISE EXCEPTION 'Contact account is unavailable' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION check_contact_account() FROM PUBLIC;
CREATE TRIGGER contact_account_link BEFORE INSERT OR UPDATE OF account_id ON contacts
  FOR EACH ROW EXECUTE FUNCTION check_contact_account();
