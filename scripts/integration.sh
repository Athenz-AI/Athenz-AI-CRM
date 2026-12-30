#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
source scripts/local-env.sh
docker compose up -d --no-recreate --wait --wait-timeout 240 db identity
db=crm_it_$(openssl rand -hex 8)
admin() { docker compose exec -T db "$@"; }
admin createdb -U postgres -O crm_migrator "$db"
trap 'admin dropdb -U postgres "$db"' EXIT
admin psql -U postgres -d "$db" -v ON_ERROR_STOP=1 <<'SQL'
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO crm_app;
ALTER DEFAULT PRIVILEGES FOR ROLE crm_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
SQL
export DB_URL="jdbc:postgresql://localhost:5434/$db"
scripts/maven.sh -B -ntp -Pbundle clean verify
# Independent, read-only examination of the disposable test database.
admin psql -U postgres -d "$db" -v ON_ERROR_STOP=1 <<'SQL'
DO $$
BEGIN
  IF (SELECT count(*) FROM audit_log) = 0 OR EXISTS (
    SELECT 1 FROM audit_log a LEFT JOIN members m
      ON a.tenant_id=m.tenant_id AND a.member_id=m.id
    WHERE m.id IS NULL OR cardinality(a.changed_fields)=0
      OR NOT a.changed_fields <@ ARRAY['name','email','role','status','actor']
  ) OR EXISTS (
    SELECT FROM members m LEFT JOIN audit_log a
      ON a.tenant_id=m.tenant_id AND a.member_id=m.id
    GROUP BY m.tenant_id,m.id,m.version HAVING count(a.id)<>m.version
  ) THEN RAISE EXCEPTION 'Audit invariant failed'; END IF;
  IF EXISTS (
    SELECT FROM leads l LEFT JOIN lead_audit a
      ON a.tenant_id=l.tenant_id AND a.lead_id=l.id AND a.actor=l.created_by
      AND a.operation='lead.created'
    WHERE a.lead_id IS NULL
  ) OR NOT EXISTS (SELECT FROM lead_audit) THEN
    RAISE EXCEPTION 'Lead creation audit invariant failed';
  END IF;
  IF NOT EXISTS (SELECT FROM lead_merges) OR EXISTS (
    SELECT FROM leads l LEFT JOIN lead_merges m ON m.tenant_id=l.tenant_id AND m.source_id=l.id
    WHERE (l.merged_at IS NULL) <> (m.source_id IS NULL)
  ) OR EXISTS (
    SELECT FROM lead_merges m
    JOIN leads survivor ON survivor.tenant_id=m.tenant_id AND survivor.id=m.survivor_id
    LEFT JOIN lead_audit a ON a.tenant_id=m.tenant_id AND a.lead_id=m.source_id AND a.operation='lead.merged'
    WHERE survivor.merged_at IS NOT NULL OR a.actor IS DISTINCT FROM m.actor OR a.request_id IS DISTINCT FROM m.request_id
  ) OR EXISTS (
    SELECT FROM lead_audit a LEFT JOIN lead_merges m ON m.tenant_id=a.tenant_id AND m.source_id=a.lead_id
    WHERE a.operation='lead.merged' AND m.source_id IS NULL
  ) THEN
    RAISE EXCEPTION 'Lead merge audit or canonical reference invariant failed';
  END IF;
  IF NOT EXISTS (SELECT FROM lead_lifecycle_audit WHERE operation='lead.archived')
     OR EXISTS (
       SELECT FROM leads l WHERE l.version <>
         1 + (l.merged_at IS NOT NULL)::int +
         (SELECT count(*) FROM lead_lifecycle_audit a WHERE a.tenant_id=l.tenant_id AND a.lead_id=l.id)
     ) OR EXISTS (
       SELECT FROM leads l WHERE (l.archived_at IS NOT NULL) <> EXISTS (
         SELECT FROM lead_lifecycle_audit a
         WHERE a.tenant_id=l.tenant_id AND a.lead_id=l.id AND a.operation='lead.archived'
           AND a.version=l.version AND a.changed_fields=ARRAY['archivedAt']
       )
     ) THEN
    RAISE EXCEPTION 'Lead lifecycle audit invariant failed';
  END IF;
END $$;
SQL
admin psql -U postgres -d "$db" -v ON_ERROR_STOP=1 <<'SQL'
DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM customer_audit WHERE operation='archived')
    OR EXISTS (
      SELECT FROM accounts a LEFT JOIN customer_audit audit
        ON a.tenant_id=audit.tenant_id AND a.id=audit.account_id
      GROUP BY a.tenant_id,a.id,a.version,a.archived_at
      HAVING count(audit.version)<>a.version
        OR count(*) FILTER (WHERE audit.operation='created' AND audit.version=1)<>1
        OR count(*) FILTER (WHERE audit.operation='archived' AND audit.version=a.version)<>(a.archived_at IS NOT NULL)::int
    )
    OR EXISTS (
      SELECT FROM contacts c LEFT JOIN customer_audit audit
        ON c.tenant_id=audit.tenant_id AND c.id=audit.contact_id
      GROUP BY c.tenant_id,c.id,c.version,c.archived_at
      HAVING count(audit.version)<>c.version
        OR count(*) FILTER (WHERE audit.operation='created' AND audit.version=1)<>1
        OR count(*) FILTER (WHERE audit.operation='archived' AND audit.version=c.version)<>(c.archived_at IS NOT NULL)::int
    )
    OR EXISTS (
      SELECT FROM customer_audit WHERE NOT changed_fields <@
        ARRAY['account_id','archived_at','domain','email','industry','location',
              'name','owner_id','phone','provenance','service_fit','version']
    )
  THEN RAISE EXCEPTION 'Account or contact audit invariant failed'; END IF;
  IF NOT EXISTS (SELECT FROM sales_access_audit WHERE operation='owner.changed')
    OR NOT EXISTS (SELECT FROM sales_access_audit WHERE operation='share.revoked')
    OR EXISTS (
      SELECT FROM sales_teams t WHERE t.version<>(
        SELECT count(*) FROM sales_access_audit a WHERE a.tenant_id=t.tenant_id AND a.resource_id=t.id
          AND a.kind='sales_teams' AND a.operation IN ('team.created','team.edited')
      )
    ) OR EXISTS (
      WITH events AS (
        SELECT tenant_id,kind,resource_id,coalesce(next_member,previous_member) member_id,
          sum(CASE WHEN operation IN ('share.granted','team.added') THEN 1 ELSE -1 END) balance
        FROM sales_access_audit WHERE operation IN ('share.granted','share.revoked','team.added','team.removed')
        GROUP BY 1,2,3,4
      ), grants AS (
        SELECT tenant_id,kind,record_id AS resource_id,member_id FROM record_shares
        UNION ALL
        SELECT tenant_id,'sales_team_members',team_id,member_id FROM sales_team_members
      )
      SELECT FROM events FULL JOIN grants USING(tenant_id,kind,resource_id,member_id)
      WHERE events.balance IS DISTINCT FROM (grants.resource_id IS NOT NULL)::int
    )
  THEN RAISE EXCEPTION 'Sales access event reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM custom_values) OR EXISTS (
    SELECT FROM custom_fields f WHERE f.version<>(
      SELECT count(*) FROM custom_field_audit a WHERE a.tenant_id=f.tenant_id
        AND a.kind=f.kind AND a.field_id=f.id AND a.record_id IS NULL
    )
  ) OR EXISTS (
    WITH value_events AS (
      SELECT tenant_id,kind,record_id,field_id,
        sum(CASE operation WHEN 'custom_values.insert' THEN 1 WHEN 'custom_values.delete' THEN -1 ELSE 0 END) balance
      FROM custom_field_audit WHERE record_id IS NOT NULL GROUP BY 1,2,3,4
    )
    SELECT FROM value_events e FULL JOIN custom_values v USING(tenant_id,kind,record_id,field_id)
    WHERE e.balance IS DISTINCT FROM (v.record_id IS NOT NULL)::int
  ) THEN RAISE EXCEPTION 'Custom field audit reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM lead_conversions)
     OR EXISTS (
       SELECT FROM lead_conversions r
       JOIN leads l ON l.tenant_id=r.tenant_id AND l.id=r.lead_id
       JOIN deals d ON d.tenant_id=r.tenant_id AND d.id=r.deal_id
       LEFT JOIN lead_qualification_audit q ON q.tenant_id=l.tenant_id AND q.lead_id=l.id
       WHERE l.merged_at IS NOT NULL OR q.qualified_at IS DISTINCT FROM l.qualified_at
         OR q.version >= l.version OR d.account_id<>r.account_id OR d.contact_id<>r.contact_id
     )
     OR EXISTS (
       SELECT FROM deals d LEFT JOIN lead_conversions r ON r.tenant_id=d.tenant_id AND r.deal_id=d.id
       WHERE r.deal_id IS NULL AND d.request_key IS NULL
     )
  THEN RAISE EXCEPTION 'Lead conversion audit reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM deal_stage_history WHERE from_stage_id IS NOT NULL)
     OR EXISTS (
       SELECT FROM deals d
       LEFT JOIN LATERAL (
         SELECT h.* FROM deal_stage_history h WHERE h.tenant_id=d.tenant_id AND h.deal_id=d.id
         ORDER BY h.version DESC LIMIT 1
       ) latest ON true
       WHERE latest.version IS NULL OR d.version <> (
         SELECT count(*) FROM deal_audit a WHERE a.tenant_id=d.tenant_id AND a.deal_id=d.id
       )
       OR (d.stage_id,d.pipeline_version,d.outcome,d.amount,d.currency,d.close_date,d.lost_reason)
          IS DISTINCT FROM
          (latest.to_stage_id,latest.to_pipeline_version,latest.outcome,latest.amount,
           latest.currency,latest.close_date,latest.lost_reason)
     )
  THEN RAISE EXCEPTION 'Deal stage and audit reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM outreach_events WHERE operation='RESTORED')
     OR EXISTS (
       SELECT FROM leads l WHERE l.permission_basis='DO_NOT_CONTACT' AND NOT EXISTS (
         SELECT FROM outreach_suppressions s
         WHERE s.tenant_id=l.tenant_id AND s.kind='LEAD' AND s.value_key=l.id::text
       )
     ) OR EXISTS (
       SELECT FROM outreach_suppressions s
       JOIN outreach_events o ON o.tenant_id=s.tenant_id AND o.id=s.opted_out_event
       LEFT JOIN outreach_events r ON r.tenant_id=s.tenant_id AND r.id=s.restored_event
       WHERE o.operation<>'OPTED_OUT' OR (s.restored_event IS NOT NULL AND
         (r.operation<>'RESTORED' OR r.created_at<o.created_at))
     ) OR EXISTS (
       SELECT FROM agent_runs a
       JOIN leads l ON l.tenant_id=a.tenant_id AND l.id=a.lead_id
       JOIN outreach_suppressions s ON s.tenant_id=l.tenant_id AND s.restored_event IS NULL AND (
         (s.kind='LEAD' AND s.value_key=l.id::text) OR (s.kind='EMAIL' AND s.value_key=l.email_key)
         OR (s.kind='PHONE' AND s.value_key=l.phone_key))
       WHERE a.mode IN ('EMAIL','VOICE') AND a.status IN ('QUEUED','RUNNING','REVIEW','APPROVED')
         AND NOT EXISTS (SELECT FROM gmail_delivery d WHERE d.tenant_id=a.tenant_id AND d.actor=a.actor AND d.run_id=a.id)
     )
  THEN RAISE EXCEPTION 'Opt-out reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM task_audit WHERE operation='task.reassigned') OR NOT EXISTS (SELECT FROM export_audit) OR EXISTS (
       SELECT FROM tasks t WHERE t.version<>(SELECT count(*) FROM task_audit a WHERE a.tenant_id=t.tenant_id AND a.task_id=t.id)
     ) OR EXISTS (
       SELECT FROM tasks t JOIN LATERAL (
         SELECT next_assignee FROM task_audit a WHERE a.tenant_id=t.tenant_id AND a.task_id=t.id AND next_assignee IS NOT NULL ORDER BY version DESC LIMIT 1
       ) latest ON true WHERE latest.next_assignee<>t.assignee_id
     ) OR EXISTS (
       SELECT FROM import_jobs j WHERE j.imported<>(SELECT count(*) FROM import_rows r WHERE r.tenant_id=j.tenant_id AND r.job_id=j.id AND r.state='IMPORTED')
         OR (j.status='DONE' AND EXISTS (SELECT FROM import_rows r WHERE r.tenant_id=j.tenant_id AND r.job_id=j.id AND r.state='VALID'))
     ) OR EXISTS (SELECT FROM import_rows WHERE lead_id IS NOT NULL GROUP BY tenant_id,lead_id HAVING count(*)>1)
  THEN RAISE EXCEPTION 'Task, import or export reconciliation failed'; END IF;
  IF NOT EXISTS (SELECT FROM erasures) OR EXISTS (
       SELECT FROM erasures e JOIN leads l ON l.tenant_id=e.tenant_id AND l.id=ANY(e.lead_ids)
       WHERE l.erased_at IS NULL OR (l.name,l.company,l.email,l.email_key,l.phone,l.phone_key,l.domain)<>('Erased person','','','','','','')
     ) OR EXISTS (
       SELECT FROM erasures e JOIN contacts c ON c.tenant_id=e.tenant_id AND c.id=ANY(e.contact_ids)
       WHERE c.erased_at IS NULL OR (c.name,c.email,c.email_key,c.phone,c.phone_key)<>('Erased person','','','','')
     ) OR EXISTS (
       SELECT FROM leads l WHERE l.erased_at IS NOT NULL AND NOT EXISTS (SELECT FROM erasures e WHERE e.tenant_id=l.tenant_id AND l.id=ANY(e.lead_ids))
     )
  THEN RAISE EXCEPTION 'Erasure reconciliation failed'; END IF;
  IF EXISTS (
       SELECT FROM workspaces w LEFT JOIN workspace_usage u ON u.tenant_id=w.tenant_id
       WHERE coalesce(u.records,0)<>(SELECT count(*) FROM leads WHERE tenant_id=w.tenant_id)+(SELECT count(*) FROM accounts WHERE tenant_id=w.tenant_id)
         +(SELECT count(*) FROM contacts WHERE tenant_id=w.tenant_id)+(SELECT count(*) FROM deals WHERE tenant_id=w.tenant_id)
     )
  THEN RAISE EXCEPTION 'Usage reconciliation failed'; END IF;
END
$$;
SQL
