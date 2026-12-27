-- A guessed workspace context alone must not grant metadata access.
CREATE POLICY active_actor ON audit_log AS RESTRICTIVE FOR INSERT TO crm_app
WITH CHECK (EXISTS (
  SELECT FROM members m WHERE m.tenant_id=audit_log.tenant_id
    AND m.actor=actor_id() AND m.status='ACTIVE'
));
CREATE POLICY active_actor ON receipts AS RESTRICTIVE FOR ALL TO crm_app
USING (EXISTS (
  SELECT FROM members m WHERE m.tenant_id=receipts.tenant_id
    AND m.actor=actor_id() AND m.status='ACTIVE'
));
