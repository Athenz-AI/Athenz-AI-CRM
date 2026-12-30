-- Synthetic load data for a disposable database only: 20 workspaces of 10,000 leads and one of 100,000.
-- Each workspace also gets one account, contact and deal for every ten leads, and six members.
-- Person 6 is a new representative who owns nothing. Person 3 manages person 4 through a team.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL seed=0.42;
CREATE TEMP TABLE sizes AS SELECT n,CASE WHEN n=21 THEN 100000 ELSE 10000 END AS leads,
  ('10000000-0000-4000-8000-'||lpad(n::text,12,'0'))::uuid AS tenant FROM generate_series(1,21) n;
CREATE TEMP TABLE people AS SELECT s.n,s.tenant,p,gen_random_uuid() AS actor,gen_random_uuid() AS member,
  (ARRAY['OWNER','ADMIN','MANAGER','REP','REP','REP'])[p] AS role FROM sizes s,generate_series(1,6) p;
INSERT INTO identities(id,issuer,subject) SELECT actor,'https://load.example.test','load-'||n||'-'||p FROM people;
-- Workspace triggers stay on so each workspace gets its real default pipeline.
DO $$
DECLARE w record;
BEGIN
  FOR w IN SELECT * FROM people WHERE p=1 ORDER BY n LOOP
    PERFORM set_config('crm.tenant',w.tenant::text,true),set_config('crm.actor',w.actor::text,true),
      set_config('crm.request',gen_random_uuid()::text,true);
    INSERT INTO workspaces(tenant_id,name,creator,creation_key) VALUES (w.tenant,'Load '||w.n,w.actor,gen_random_uuid());
    -- Check the default pipeline while this workspace is still the current one.
    SET CONSTRAINTS ALL IMMEDIATE;
    SET CONSTRAINTS ALL DEFERRED;
  END LOOP;
END $$;
SET LOCAL session_replication_role=replica;
INSERT INTO members(tenant_id,id,actor,email,role,status)
  SELECT tenant,member,actor,'load-'||n||'-'||p||'@example.test',role,'ACTIVE' FROM people;
-- About 5% repeat an email, 3% a phone, 20% share a domain or company. Some values are blank. 3% are archived, 2% merged.
INSERT INTO leads(tenant_id,owner_id,created_by,request_key,fingerprint,name,company,company_key,email,email_key,phone,phone_key,
                  domain,domain_key,source,channel,provenance,permission_basis,created_at,archived_at,merged_at)
  SELECT tenant,member,actor,gen_random_uuid(),sha256('load'),'Lead '||i,c,lower(c),e,e,f,f,d,d,
    'EVENT','PHONE','Synthetic load data',(ARRAY['CONSENT_RECORDED','UNKNOWN','OTHER_BASIS_RECORDED'])[1+i%3],
    now()-make_interval(mins=>i),CASE WHEN i%33=0 AND i%50<>1 THEN now() END,CASE WHEN i%50=1 THEN now() END
  FROM (
    SELECT s.tenant,s.n,i,1+i%5 AS p,
      CASE WHEN i%7=0 THEN '' WHEN random()<0.2 THEN 'Shared Studio '||(random()*s.leads/20)::int ELSE 'Company '||i END AS c,
      CASE WHEN i%11=0 THEN '' WHEN random()<0.05 THEN 'person'||(random()*s.leads)::int||'@load.example.test' ELSE 'person'||i||'@load.example.test' END AS e,
      CASE WHEN i%3=0 THEN '' WHEN random()<0.03 THEN '+1202'||lpad((random()*s.leads)::int::text,7,'0') ELSE '+1202'||lpad(i::text,7,'0') END AS f,
      CASE WHEN i%4=0 THEN '' WHEN random()<0.2 THEN 'shared'||(random()*s.leads/20)::int||'.example.test' ELSE 'site'||i||'.example.test' END AS d
    FROM sizes s,generate_series(1,s.leads) i
  ) g JOIN people USING(tenant,p);
INSERT INTO accounts(tenant_id,id,owner_id,created_by,request_key,fingerprint,name,domain,domain_key,industry,location,service_fit,created_at)
  SELECT s.tenant,md5('a'||s.n||'-'||i)::uuid,member,actor,gen_random_uuid(),sha256('load'),'Account '||i,'site'||i||'.example.test','site'||i||'.example.test','','','',now()-make_interval(mins=>i)
  FROM sizes s,generate_series(1,s.leads/10) i JOIN LATERAL (SELECT 1+i%5 AS p) q ON true JOIN people USING(p) WHERE people.tenant=s.tenant;
INSERT INTO contacts(tenant_id,id,owner_id,created_by,request_key,fingerprint,account_id,name,email,email_key,phone,phone_key,provenance,created_at)
  SELECT a.tenant_id,md5('c'||a.id)::uuid,a.owner_id,a.created_by,gen_random_uuid(),sha256('load'),a.id,'Contact '||a.name,
    'contact-'||a.domain||'@load.example.test','contact-'||a.domain||'@load.example.test','','','Synthetic load data',a.created_at FROM accounts a;
INSERT INTO deals(tenant_id,owner_id,created_by,request_key,fingerprint,title,account_id,contact_id,pipeline_id,pipeline_version,stage_id,created_at)
  SELECT c.tenant_id,c.owner_id,c.created_by,gen_random_uuid(),sha256('load'),'Deal '||c.name,c.account_id,c.id,p.id,p.version,s.id,c.created_at
  FROM contacts c JOIN pipelines p ON p.tenant_id=c.tenant_id
  JOIN pipeline_stages s ON s.tenant_id=p.tenant_id AND s.pipeline_id=p.id AND s.version=p.version
    AND s.position=1+abs(hashtext(c.id::text))%6;
INSERT INTO sales_teams(tenant_id,name,created_by,request_key,fingerprint) SELECT tenant,'Field team',actor,gen_random_uuid(),sha256('load') FROM people WHERE p=1;
INSERT INTO sales_team_members(tenant_id,team_id,member_id) SELECT t.tenant_id,t.id,member FROM sales_teams t JOIN people ON tenant=t.tenant_id AND p IN (3,4);
INSERT INTO record_shares(tenant_id,kind,record_id,member_id)
  SELECT l.tenant_id,'leads',l.id,p.member FROM leads l JOIN people p ON p.tenant=l.tenant_id AND p.p=6 WHERE abs(hashtext(l.id::text))%500=0;
INSERT INTO tasks(tenant_id,title,type,priority,due_date,assignee_id,kind,record_id,created_by,request_key,fingerprint,created_at)
  SELECT tenant_id,'Follow up '||name,'CALL','NORMAL',current_date+(abs(hashtext(id::text))%60)-30,owner_id,'leads',id,created_by,gen_random_uuid(),sha256('load'),created_at
  FROM leads WHERE merged_at IS NULL AND abs(hashtext(id::text))%10=0;
-- One percent of people have opted out by email.
WITH picked AS (SELECT tenant_id,id,created_by,email_key,gen_random_uuid() AS event FROM leads
                WHERE email_key<>'' AND merged_at IS NULL AND abs(hashtext(id::text))%100=0), noted AS (
  INSERT INTO outreach_events(tenant_id,id,operation,lead_id,channel,reason,actor,request_id)
  SELECT tenant_id,event,'OPTED_OUT',id,'EMAIL','Synthetic load data',created_by,gen_random_uuid() FROM picked)
INSERT INTO outreach_suppressions(tenant_id,kind,value_key,opted_out_event)
  SELECT tenant_id,'EMAIL',email_key,event FROM picked ON CONFLICT DO NOTHING;
COMMIT;
ANALYZE;
