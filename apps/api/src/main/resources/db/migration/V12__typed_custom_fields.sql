CREATE TABLE custom_fields (
  tenant_id uuid NOT NULL REFERENCES workspaces,
  kind text NOT NULL CHECK (kind IN ('leads','accounts','contacts')),
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  name varchar(80) NOT NULL CHECK (btrim(name)<>''),
  field_type text NOT NULL CHECK (field_type IN ('TEXT','NUMBER','DATE','BOOLEAN','CHOICE')),
  required boolean NOT NULL,
  options text[] NOT NULL DEFAULT '{}',
  version bigint NOT NULL DEFAULT 1 CHECK (version>0),
  created_by uuid NOT NULL REFERENCES identities,
  request_key uuid NOT NULL,
  fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
  PRIMARY KEY(tenant_id,kind,id),
  UNIQUE(tenant_id,created_by,request_key),
  CHECK (CASE WHEN field_type='CHOICE' THEN cardinality(options) BETWEEN 1 AND 30
              ELSE cardinality(options)=0 END),
  CHECK (array_position(options,NULL) IS NULL)
);
CREATE UNIQUE INDEX custom_field_name ON custom_fields(tenant_id,kind,lower(name));
ALTER TABLE custom_fields ENABLE ROW LEVEL SECURITY;
ALTER TABLE custom_fields FORCE ROW LEVEL SECURITY;
CREATE POLICY field_read ON custom_fields FOR SELECT TO crm_app
  USING (tenant_id=workspace_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP'));
CREATE POLICY field_create ON custom_fields FOR INSERT TO crm_app
  WITH CHECK (tenant_id=workspace_id() AND team_manager() AND created_by=actor_id());
CREATE POLICY field_edit ON custom_fields FOR UPDATE TO crm_app
  USING (tenant_id=workspace_id() AND team_manager());
GRANT SELECT, INSERT (tenant_id,kind,name,field_type,required,options,created_by,request_key,fingerprint),
  UPDATE (name,required,options,version) ON custom_fields TO crm_app;

CREATE TABLE custom_values (
  tenant_id uuid NOT NULL,
  kind text NOT NULL,
  record_id uuid NOT NULL,
  field_id uuid NOT NULL,
  value varchar(500) NOT NULL CHECK (btrim(value)<>''),
  lead_id uuid GENERATED ALWAYS AS (CASE WHEN kind='leads' THEN record_id END) STORED,
  account_id uuid GENERATED ALWAYS AS (CASE WHEN kind='accounts' THEN record_id END) STORED,
  contact_id uuid GENERATED ALWAYS AS (CASE WHEN kind='contacts' THEN record_id END) STORED,
  PRIMARY KEY(tenant_id,kind,record_id,field_id),
  FOREIGN KEY (tenant_id,kind,field_id) REFERENCES custom_fields(tenant_id,kind,id),
  FOREIGN KEY (tenant_id,lead_id) REFERENCES leads(tenant_id,id),
  FOREIGN KEY (tenant_id,account_id) REFERENCES accounts(tenant_id,id),
  FOREIGN KEY (tenant_id,contact_id) REFERENCES contacts(tenant_id,id)
);
CREATE INDEX custom_value_lookup ON custom_values(tenant_id,kind,field_id,value);
ALTER TABLE custom_values ENABLE ROW LEVEL SECURITY;
ALTER TABLE custom_values FORCE ROW LEVEL SECURITY;

-- The caller's row policies apply to each parent lookup, including current shares and team grants.
CREATE FUNCTION field_record_visible(record_kind text, record_key uuid, require_active boolean)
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
    ELSE false END
$$;
REVOKE ALL ON FUNCTION field_record_visible(text,uuid,boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION field_record_visible(text,uuid,boolean) TO crm_app;
CREATE POLICY value_read ON custom_values FOR SELECT TO crm_app
  USING (tenant_id=workspace_id() AND field_record_visible(kind,record_id,false));
CREATE POLICY value_write ON custom_values FOR ALL TO crm_app
  USING (tenant_id=workspace_id() AND field_record_visible(kind,record_id,true))
  WITH CHECK (tenant_id=workspace_id() AND field_record_visible(kind,record_id,true));
GRANT SELECT, INSERT (tenant_id,kind,record_id,field_id,value), UPDATE (value), DELETE ON custom_values TO crm_app;

CREATE TABLE custom_field_audit (
  tenant_id uuid NOT NULL,
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  actor uuid NOT NULL REFERENCES identities,
  request_id uuid NOT NULL,
  kind text NOT NULL,
  record_id uuid,
  field_id uuid NOT NULL,
  operation text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY(tenant_id,id),
  FOREIGN KEY (tenant_id,kind,field_id) REFERENCES custom_fields(tenant_id,kind,id)
);
CREATE INDEX field_history ON custom_field_audit(tenant_id,kind,field_id,created_at);
ALTER TABLE custom_field_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE custom_field_audit FORCE ROW LEVEL SECURITY;
CREATE POLICY field_audit_append ON custom_field_audit FOR INSERT TO crm_migrator
  WITH CHECK (tenant_id=workspace_id() AND actor=actor_id());

CREATE FUNCTION log_custom_field() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
DECLARE
  scope_id uuid;
  object_kind text;
  object_id uuid;
  definition uuid;
BEGIN
  IF TG_OP='DELETE' THEN
    scope_id:=OLD.tenant_id;
    object_kind:=OLD.kind;
    object_id:=OLD.record_id;
    definition:=OLD.field_id;
  ELSE
    scope_id:=NEW.tenant_id;
    object_kind:=NEW.kind;
    IF TG_TABLE_NAME='custom_fields' THEN
      IF TG_OP='UPDATE' AND NEW.version<>OLD.version+1 THEN
        RAISE EXCEPTION 'Invalid field version' USING ERRCODE='23514';
      END IF;
      definition:=NEW.id;
    ELSE
      object_id:=NEW.record_id;
      definition:=NEW.field_id;
    END IF;
  END IF;
  INSERT INTO public.custom_field_audit(tenant_id,actor,request_id,kind,record_id,field_id,operation)
  VALUES (scope_id,public.actor_id(),nullif(current_setting('crm.request',true),'')::uuid,
          object_kind,object_id,definition,TG_TABLE_NAME||'.'||lower(TG_OP));
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION log_custom_field() FROM PUBLIC;
CREATE TRIGGER field_definition_event AFTER INSERT OR UPDATE ON custom_fields
  FOR EACH ROW EXECUTE FUNCTION log_custom_field();
CREATE TRIGGER field_value_event AFTER INSERT OR UPDATE OR DELETE ON custom_values
  FOR EACH ROW EXECUTE FUNCTION log_custom_field();
