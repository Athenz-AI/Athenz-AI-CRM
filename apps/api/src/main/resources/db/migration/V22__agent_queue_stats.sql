-- Totals for monitoring. crm_app cannot see other members' runs, and this returns no identifiers.
CREATE FUNCTION agent_queue_stats() RETURNS TABLE(waiting bigint, oldest_seconds double precision, running bigint, failed_last_hour bigint)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,public,pg_temp AS $$
  SELECT count(*) FILTER (WHERE status='QUEUED' AND coalesce(available_at,due_at)<=now()),
    coalesce(extract(epoch FROM now()-min(coalesce(available_at,due_at)) FILTER (WHERE status='QUEUED' AND coalesce(available_at,due_at)<=now())),0),
    count(*) FILTER (WHERE status='RUNNING'),
    count(*) FILTER (WHERE status='FAILED' AND finished_at>now()-interval '1 hour')
  FROM public.agent_runs WHERE status IN ('QUEUED','RUNNING','FAILED')
$$;
REVOKE ALL ON FUNCTION agent_queue_stats() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION agent_queue_stats() TO crm_app;
CREATE INDEX agent_failed ON agent_runs(finished_at) WHERE status='FAILED';
