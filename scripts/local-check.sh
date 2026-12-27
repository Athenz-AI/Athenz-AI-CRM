#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck disable=SC1091
source .env
runtime=$(PGPASSWORD="$DB_PASSWORD" psql -XAtq -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5434 -U crm_app -d crm -c "
  SELECT NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR
    pg_has_role('crm_migrator','MEMBER') OR has_schema_privilege('public','CREATE'))
    AND has_schema_privilege('public','USAGE')
  FROM pg_roles WHERE rolname=current_user")
[[ $runtime == t ]] || { echo 'Unsafe runtime role' >&2; exit 1; }
migration=$(PGPASSWORD="$MIGRATION_PASSWORD" psql -XAtq -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5434 -U crm_migrator -d crm -c "
  SELECT NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb)
    AND has_schema_privilege('public','CREATE')
  FROM pg_roles WHERE rolname=current_user")
[[ $migration == t ]] || { echo 'Unsafe migration role' >&2; exit 1; }
echo 'PostgreSQL roles verified'
curl -fsS --max-time 10 http://localhost:8180/realms/crm/.well-known/openid-configuration |
  python3 -c 'import json,sys
config=json.load(sys.stdin)
if config["issuer"] != "http://localhost:8180/realms/crm": sys.exit("Bad OIDC issuer")'
echo 'OIDC discovery verified'
bucket=http://127.0.0.1:8333/crm-private
status=$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$bucket")
[[ $status == 403 ]] || { echo "Anonymous S3 request returned $status, expected 403" >&2; exit 1; }
printf 'user = "%s:%s"\n' "$S3_ACCESS_KEY" "$S3_SECRET_KEY" |
  curl -fsS --max-time 10 -K - --aws-sigv4 aws:amz:us-east-1:s3 "$bucket" -o /dev/null
echo 'Anonymous S3 listing denied and signed listing accepted'
key="$bucket/smoke-$(openssl rand -hex 16)"
signed_object() {
  printf 'user = "%s:%s"\n' "$S3_ACCESS_KEY" "$S3_SECRET_KEY" |
    curl -fsS --max-time 15 -K - --aws-sigv4 aws:amz:us-east-1:s3 "$@" "$key"
}
signed_object -X PUT --data-binary "synthetic"
trap 'signed_object -X DELETE' EXIT
[[ $(signed_object) == synthetic ]] || { echo 'Unexpected S3 content' >&2; exit 1; }
status=$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$key")
[[ $status == 403 ]] || { echo "Anonymous S3 object returned $status, expected 403" >&2; exit 1; }
trap - EXIT
signed_object -X DELETE
echo 'S3 object write, read, anonymous denial and cleanup verified'
