ALTER TABLE deals
  ALTER COLUMN account_id DROP NOT NULL,
  ALTER COLUMN contact_id DROP NOT NULL,
  ADD COLUMN details varchar(2000),
  ADD COLUMN requirements varchar(2000),
  ADD COLUMN delivery_team varchar(200),
  ADD CHECK ((account_id IS NULL) = (contact_id IS NULL)),
  ADD CHECK (account_id IS NOT NULL OR (
    details IS NOT NULL AND btrim(details) <> '' AND
    requirements IS NOT NULL AND btrim(requirements) <> '' AND
    delivery_team IS NOT NULL AND btrim(delivery_team) <> ''
  ));
GRANT INSERT (details,requirements,delivery_team) ON deals TO crm_app;
ALTER POLICY deal_create ON deals WITH CHECK (
  tenant_id = workspace_id() AND created_by = actor_id() AND lead_role() IN ('OWNER','ADMIN','MANAGER','REP')
  AND (
    owner_id = (SELECT id FROM members WHERE tenant_id = workspace_id() AND actor = actor_id() AND status = 'ACTIVE')
    OR (owner_id IS NULL AND request_key IS NOT NULL AND team_manager())
  )
  AND ((request_key IS NOT NULL AND account_id IS NULL AND contact_id IS NULL) OR (
  EXISTS (SELECT FROM accounts a WHERE a.tenant_id = deals.tenant_id AND a.id = deals.account_id AND a.archived_at IS NULL)
  AND EXISTS (
    SELECT FROM contacts c WHERE c.tenant_id = deals.tenant_id AND c.id = deals.contact_id
      AND c.account_id = deals.account_id AND c.archived_at IS NULL
  )
  ))
  AND EXISTS (
    SELECT FROM pipelines p JOIN pipeline_stages s
      ON s.tenant_id = p.tenant_id AND s.pipeline_id = p.id AND s.version = p.version
    WHERE p.tenant_id = deals.tenant_id AND p.id = deals.pipeline_id AND p.version = deals.pipeline_version
      AND s.id = deals.stage_id AND s.position = 1 AND s.outcome = 'OPEN'
  )
);
