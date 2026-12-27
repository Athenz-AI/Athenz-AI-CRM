CREATE FUNCTION team_owner() RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT EXISTS (SELECT FROM public.members WHERE tenant_id=public.workspace_id()
    AND actor=public.actor_id() AND status='ACTIVE' AND role='OWNER')
$$;
REVOKE ALL ON FUNCTION team_owner() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION team_owner() TO crm_app;

CREATE POLICY grant_admin ON members AS RESTRICTIVE FOR INSERT TO crm_app
WITH CHECK (role <> 'ADMIN' OR team_owner());

-- Existing admins can only be revoked by the owner. The invitee may still
-- activate a pending admin grant for their own verified identity.
CREATE POLICY protect_admin ON members AS RESTRICTIVE FOR UPDATE TO crm_app
USING (role <> 'ADMIN' OR team_owner() OR
       (status='INVITED' AND email=current_setting('crm.email',true)))
WITH CHECK (role <> 'ADMIN' OR team_owner() OR
            (status='ACTIVE' AND actor=actor_id() AND email=current_setting('crm.email',true)));
