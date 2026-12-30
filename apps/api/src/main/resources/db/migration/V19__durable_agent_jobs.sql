-- PostgreSQL is the only queue. A lease shows which worker owns a running job and when it may be taken over.
ALTER TABLE agent_runs
  ADD COLUMN available_at timestamptz,
  ADD COLUMN attempts integer NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
  ADD COLUMN lease_token uuid,
  ADD COLUMN lease_until timestamptz,
  ADD COLUMN failure text NOT NULL DEFAULT ''
    CHECK (failure IN ('','MODEL_UNAVAILABLE','INVALID_OUTPUT','RECORD_CHANGED','ACCESS_LOST','TIMED_OUT'));
-- The table owner cannot update other workspaces under forced RLS, so existing rows use due_at until claimed.
CREATE INDEX agent_queue ON agent_runs(coalesce(available_at,due_at),created_at) WHERE status IN ('QUEUED','RUNNING');

-- crm_app cannot see jobs across workspaces or actors. These policies serve only the two fixed functions below.
CREATE POLICY worker_claim ON agent_runs FOR SELECT TO crm_migrator USING (status IN ('QUEUED','RUNNING'));
CREATE POLICY worker_move ON agent_runs FOR UPDATE TO crm_migrator
  USING (status IN ('QUEUED','RUNNING')) WITH CHECK (status IN ('QUEUED','RUNNING','FAILED'));
CREATE POLICY worker_failed ON agent_runs FOR SELECT TO crm_migrator USING (status='FAILED' AND lease_token IS NULL);
CREATE POLICY worker_identity ON identities FOR SELECT TO crm_migrator USING (true);

-- Returns no customer data. Membership, access, version, consent and opt-outs are rechecked in the actor's own context.
CREATE FUNCTION claim_agent_run(lease_seconds integer)
RETURNS TABLE(tenant_id uuid,id uuid,mode text,record_id uuid,issuer text,subject text,email text,lease_token uuid)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
#variable_conflict use_column
DECLARE
  picked public.agent_runs%ROWTYPE;
  token uuid := gen_random_uuid();
BEGIN
  IF lease_seconds IS NULL OR lease_seconds NOT BETWEEN 1 AND 3600 THEN
    RAISE EXCEPTION 'Invalid lease' USING ERRCODE='22023';
  END IF;
  UPDATE public.agent_runs r
    SET status='FAILED',failure='TIMED_OUT',finished_at=now(),lease_token=NULL,lease_until=NULL
    FROM (SELECT x.tenant_id,x.actor,x.id FROM public.agent_runs x
          WHERE x.status='RUNNING' AND x.attempts>=3 AND coalesce(x.lease_until,'-infinity')<=now()
          FOR UPDATE SKIP LOCKED) dead
    WHERE r.tenant_id=dead.tenant_id AND r.actor=dead.actor AND r.id=dead.id;
  SELECT r.* INTO picked FROM public.agent_runs r
    WHERE (r.status='QUEUED' AND coalesce(r.available_at,r.due_at)<=now())
       OR (r.status='RUNNING' AND r.attempts<3 AND coalesce(r.lease_until,'-infinity')<=now())
    ORDER BY coalesce(r.available_at,r.due_at),r.created_at LIMIT 1 FOR UPDATE SKIP LOCKED;
  IF NOT FOUND THEN RETURN; END IF;
  UPDATE public.agent_runs r
    SET status='RUNNING',attempts=least(r.attempts+1,3),started_at=now(),
        lease_token=token,lease_until=now()+make_interval(secs=>lease_seconds)
    WHERE r.tenant_id=picked.tenant_id AND r.actor=picked.actor AND r.id=picked.id;
  RETURN QUERY SELECT picked.tenant_id,picked.id,picked.mode,coalesce(picked.lead_id,picked.deal_id),
      i.issuer,i.subject,
      coalesce((SELECT m.email::text FROM public.members m WHERE m.tenant_id=picked.tenant_id
                AND m.actor=picked.actor AND m.status='ACTIVE'),''),token
    FROM public.identities i WHERE i.id=picked.actor;
END
$$;

-- The lease token authorizes this call, so it also works after the actor has lost access.
CREATE FUNCTION fail_agent_run(run_tenant uuid,run_id uuid,token uuid,reason text,retry_seconds integer) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  UPDATE public.agent_runs r SET
    status=CASE WHEN retry_seconds IS NOT NULL AND r.attempts<3 THEN 'QUEUED' ELSE 'FAILED' END,
    available_at=CASE WHEN retry_seconds IS NOT NULL AND r.attempts<3
      THEN now()+make_interval(secs=>least(greatest(retry_seconds,0),3600)*power(2,r.attempts-1)) ELSE r.available_at END,
    finished_at=CASE WHEN retry_seconds IS NOT NULL AND r.attempts<3 THEN NULL ELSE now() END,
    failure=reason,lease_token=NULL,lease_until=NULL
  WHERE r.tenant_id=run_tenant AND r.id=run_id AND r.status='RUNNING' AND r.lease_token=token;
  RETURN FOUND;
END
$$;
REVOKE ALL ON FUNCTION claim_agent_run(integer),fail_agent_run(uuid,uuid,uuid,text,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION claim_agent_run(integer),fail_agent_run(uuid,uuid,uuid,text,integer) TO crm_app;

-- The application may only create queued work. Claims and failures go through the functions above.
REVOKE INSERT ON agent_runs FROM crm_app;
GRANT INSERT (tenant_id,request_key,mode,lead_id,deal_id,record_version,delay_minutes,due_at,available_at,model)
  ON agent_runs TO crm_app;
REVOKE UPDATE (started_at) ON agent_runs FROM crm_app;
GRANT UPDATE (lease_token,lease_until,failure) ON agent_runs TO crm_app;
