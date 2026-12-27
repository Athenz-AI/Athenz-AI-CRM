-- Bound fuzzy review to the most recent visible leads with the same initial company characters.
CREATE INDEX leads_company_candidates ON leads(tenant_id,left(company_key,3),created_at DESC,id DESC)
WHERE char_length(company_key)>=6;
