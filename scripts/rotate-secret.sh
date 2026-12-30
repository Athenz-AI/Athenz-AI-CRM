#!/usr/bin/env bash
# Replace one runtime secret without printing it, restart, and put the old one back if the CRM does not recover.
#   rotate-secret.sh database   needs PGHOST, PGPORT and an administrator in PGUSER with a .pgpass entry
#   rotate-secret.sh identity   needs IDENTITY_CONFIG, KC_ADMIN_CLIENT and KC_ADMIN_SECRET
set -euo pipefail
umask 077
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
file=${ATHENZ_SETTINGS:-/etc/athenz}/runtime.env
management=${ATHENZ_MANAGEMENT:-http://127.0.0.1:8081}
service=${ATHENZ_SYSTEMCTL:-systemctl}
case "${1:-}" in database) name=DB_PASSWORD ;; identity) name=OIDC_SECRET ;; *) echo 'Usage: rotate-secret.sh database|identity' >&2; exit 2 ;; esac
old=$(sed -n "s/^$name=//p" "$file")
[[ -n $old ]] || { echo "$name is not in the runtime settings" >&2; exit 1; }
new=$(openssl rand -hex 32)
set_remote() {
  if [[ $name == DB_PASSWORD ]]; then
    SECRET=$1 psql -Xq -w -d postgres -v ON_ERROR_STOP=1 <<'SQL'
\getenv secret SECRET
BEGIN;
SET LOCAL log_statement='none';
SET LOCAL log_min_error_statement='panic';
SET LOCAL password_encryption='scram-sha-256';
ALTER ROLE crm_app PASSWORD :'secret';
COMMIT;
SQL
  else
    CRM_OIDC_SECRET=$1 python3 -I "$here/identity.py" set-secret "$IDENTITY_CONFIG" >/dev/null
  fi
}
set_local() {
  SECRET=$1 awk -v name="$name" 'index($0,name"=")==1 {print name"="ENVIRON["SECRET"]; next} {print}' "$file" > "$file.new"
  chmod --reference="$file" "$file.new"
  mv "$file.new" "$file"
}
restart() {
  "$service" restart athenz-crm.service || true
  for _ in {1..90}; do
    if curl -fs --max-time 2 "$management/actuator/health/readiness" 2>/dev/null | grep -q '"UP"'; then return 0; fi
    sleep 1
  done
  return 1
}
set_remote "$new" || { echo 'ROTATION_FAILED nothing was changed' >&2; exit 1; }
set_local "$new"
if restart; then echo "ROTATED $1"; exit 0; fi
set_remote "$old"
set_local "$old"
restart || { echo 'ROTATION_FAILED the old secret is back but the CRM is not ready' >&2; exit 1; }
echo 'ROTATION_FAILED the old secret is back in use' >&2
exit 1
