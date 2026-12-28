-- Run as the caller so the existing account's visibility policy applies to unlink and replacement.
CREATE FUNCTION require_visible_previous_account() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public,pg_temp AS $$
BEGIN
  IF NOT EXISTS (
    SELECT FROM public.accounts WHERE tenant_id=OLD.tenant_id AND id=OLD.account_id
  ) THEN
    RAISE EXCEPTION 'Account link change denied' USING ERRCODE='42501';
  END IF;
  RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION require_visible_previous_account() FROM PUBLIC;
CREATE TRIGGER contact_previous_account BEFORE UPDATE OF account_id ON contacts
  FOR EACH ROW WHEN (OLD.account_id IS NOT NULL AND NEW.account_id IS DISTINCT FROM OLD.account_id)
  EXECUTE FUNCTION require_visible_previous_account();
