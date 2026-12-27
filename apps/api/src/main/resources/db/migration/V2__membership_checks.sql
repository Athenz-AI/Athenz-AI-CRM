-- These two predicates avoid recursive policies. Neither accepts caller SQL or
-- returns rows. Only the migration role can traverse the underlying tables.
CREATE POLICY policy_lookup ON members FOR SELECT TO crm_migrator USING (true);
CREATE POLICY policy_lookup ON workspaces FOR SELECT TO crm_migrator USING (true);
CREATE FUNCTION team_manager() RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (SELECT FROM public.members WHERE tenant_id=public.workspace_id()
    AND actor=public.actor_id() AND status='ACTIVE' AND role IN ('ADMIN','OWNER'))
$$;
CREATE FUNCTION is_creator() RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (SELECT FROM public.workspaces WHERE tenant_id=public.workspace_id()
    AND creator=public.actor_id())
$$;
REVOKE ALL ON FUNCTION team_manager(),is_creator() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION team_manager(),is_creator() TO crm_app;
DROP POLICY scoped ON members;
CREATE POLICY team ON members FOR SELECT TO crm_app USING (
    tenant_id=workspace_id() AND (team_manager() OR actor=actor_id() OR
    (status='INVITED' AND email=current_setting('crm.email',true) AND actor_id() IS NOT NULL))
);
CREATE POLICY add_member ON members FOR INSERT TO crm_app WITH CHECK (
    tenant_id=workspace_id() AND (
      (status='INVITED' AND team_manager()) OR
      (status='ACTIVE' AND role='OWNER' AND actor=actor_id() AND is_creator())
    )
);
CREATE POLICY transition ON members FOR UPDATE TO crm_app USING (
    tenant_id=workspace_id() AND role<>'OWNER' AND
    (team_manager() OR (status='INVITED' AND email=current_setting('crm.email',true) AND expires_at>now()))
) WITH CHECK (
    tenant_id=workspace_id() AND
    ((status='REVOKED' AND team_manager()) OR
     (status='ACTIVE' AND actor=actor_id() AND email=current_setting('crm.email',true)))
);
