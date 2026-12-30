-- The same grants as sales_granted(), returned as sets so a list query evaluates them once instead of once per row.
CREATE FUNCTION granted_records(resource_kind text) RETURNS SETOF uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT s.record_id FROM public.record_shares s
  JOIN public.members caller ON caller.tenant_id=s.tenant_id AND caller.id=s.member_id
  WHERE s.tenant_id=public.workspace_id() AND s.kind=resource_kind
    AND caller.actor=public.actor_id() AND caller.status='ACTIVE' AND caller.role IN ('MANAGER','REP')
$$;
CREATE FUNCTION granted_owners() RETURNS SETOF uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT DISTINCT peer.member_id FROM public.members caller
  JOIN public.sales_team_members mine ON mine.tenant_id=caller.tenant_id AND mine.member_id=caller.id
  JOIN public.sales_team_members peer ON peer.tenant_id=mine.tenant_id AND peer.team_id=mine.team_id
  JOIN public.members active ON active.tenant_id=peer.tenant_id AND active.id=peer.member_id
  WHERE caller.tenant_id=public.workspace_id() AND caller.actor=public.actor_id()
    AND caller.status='ACTIVE' AND caller.role='MANAGER' AND active.status='ACTIVE'
$$;
REVOKE ALL ON FUNCTION granted_records(text),granted_owners() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION granted_records(text),granted_owners() TO crm_app;

ALTER POLICY shared_read ON leads USING (tenant_id=workspace_id()
  AND (id IN (SELECT granted_records('leads')) OR owner_id IN (SELECT granted_owners())));
ALTER POLICY shared_read ON accounts USING (tenant_id=workspace_id()
  AND (id IN (SELECT granted_records('accounts')) OR owner_id IN (SELECT granted_owners())));
ALTER POLICY shared_read ON contacts USING (tenant_id=workspace_id()
  AND (id IN (SELECT granted_records('contacts')) OR owner_id IN (SELECT granted_owners())));
ALTER POLICY deal_read ON deals USING (tenant_id=workspace_id() AND (
  (SELECT lead_role()) IN ('OWNER','ADMIN') OR (
    (SELECT lead_role()) IN ('MANAGER','REP') AND (
      owner_id=(SELECT id FROM members WHERE tenant_id=workspace_id() AND actor=actor_id() AND status='ACTIVE')
      OR id IN (SELECT granted_records('deals')) OR owner_id IN (SELECT granted_owners())
    )
  )
));
-- Update policies keep the per-record function. They only ever run on one row.

-- Row-level security cannot use an index on left(company_key,3), because left() is not leakproof. Plain equality is.
ALTER TABLE leads ADD COLUMN company_prefix text NOT NULL GENERATED ALWAYS AS
  (CASE WHEN char_length(company_key)>=6 THEN left(company_key,3) ELSE '' END) STORED;
CREATE INDEX leads_company_prefix ON leads(tenant_id,company_prefix,created_at DESC,id DESC) WHERE company_prefix<>'';
DROP INDEX leads_company_candidates;
CREATE INDEX deal_stage_recent ON deals(tenant_id,stage_id,created_at DESC,id DESC);
