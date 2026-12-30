#!/usr/bin/env bash
# Install, roll back or show a signed release on the single CRM host. Run as root.
#   deploy.sh install RELEASE_DIRECTORY
#   deploy.sh rollback
#   deploy.sh status
set -euo pipefail
home=${ATHENZ_HOME:-/opt/athenz}
settings=${ATHENZ_SETTINGS:-/etc/athenz}
management=${ATHENZ_MANAGEMENT:-http://127.0.0.1:8081}
service=${ATHENZ_SYSTEMCTL:-systemctl}
stop() { echo "DEPLOY_STOPPED $1" >&2; exit 1; }
note() { printf '%s %s\n' "$(date -u +%FT%TZ)" "$*" | tee -a "$home/history"; }
field() { sed -nE "s/^$2=([0-9a-f]+)$/\1/p" "$1/release"; }
selected() { cat "$home/$1" 2>/dev/null || true; }
choose() { echo "$2" > "$home/.$1.new"; mv "$home/.$1.new" "$home/$1"; }

verify() {
  openssl dgst -sha256 -verify "$settings/release.pub" -signature "$1/SHA256SUMS.sig" "$1/SHA256SUMS" >/dev/null 2>&1 || stop 'the signature is not valid'
  (cd "$1" && [[ $(wc -l < SHA256SUMS) == 4 ]] && sha256sum -c --quiet --strict SHA256SUMS >/dev/null 2>&1) || stop 'the files do not match the signed list'
  [[ $(field "$1" revision) =~ ^[0-9a-f]{40}$ && $(field "$1" schema) =~ ^[0-9]+$ && $(field "$1" oldest_code) =~ ^[0-9]+$ ]] || stop 'the release description is invalid'
}
# The database never moves backwards. Older code may run only if the newest installed schema still supports it.
supported() { (($(field "$1" schema) >= $(cat "$home/oldest_code" 2>/dev/null || echo 0))); }
healthy() {
  local i
  for i in {1..90}; do
    if curl -fs --max-time 2 "$management/actuator/health/readiness" 2>/dev/null | grep -q '"UP"'; then return 0; fi
    sleep 1
  done
  return 1
}
activate() {
  choose current "$1"
  "$service" restart athenz-crm.service || true
  healthy
}

install_release() {
  local source=$1 revision before
  [[ -d $source ]] || stop 'release directory not found'
  verify "$source"
  revision=$(field "$source" revision)
  before=$(selected current)
  if [[ $revision == "$before" ]] && curl -fs --max-time 5 "$management/actuator/health/readiness" 2>/dev/null | grep -q '"UP"'; then
    stop 'this release is already running'
  fi
  supported "$source" || stop 'the database schema is too new for this release'
  if [[ -n $before ]]; then
    local marker=${BACKUP_MARKER:-/var/backups/athenz/crm/CHECKED}
    [[ -s $marker ]] && (($(date +%s) - $(cat "$marker") <= 1800)) || stop 'no verified backup in the last 30 minutes'
  fi
  mkdir -p "$home/releases"
  if [[ ! -d $home/releases/$revision ]]; then
    local partial; partial=$(mktemp -d "$home/releases/.partial.XXXXXX")
    cp "$source"/{crm.jar,api.cdx.json,web.cdx.json,release,SHA256SUMS,SHA256SUMS.sig} "$partial/"
    chmod 755 "$partial"
    mv "$partial" "$home/releases/$revision"
  fi
  verify "$home/releases/$revision"
  choose next "$revision"
  # Migrations run as their own role in their own unit. The running version keeps serving, and a failure changes nothing.
  "$service" start athenz-migrate.service || { note "FAILED migration $revision"; stop 'the migration failed. The previous release is still running'; }
  if (($(field "$source" oldest_code) > $(cat "$home/oldest_code" 2>/dev/null || echo 0))); then choose oldest_code "$(field "$source" oldest_code)"; fi
  if activate "$revision"; then
    [[ -z $before || $before == "$revision" ]] || choose previous "$before"
    note "INSTALLED $revision"
    return
  fi
  note "UNHEALTHY $revision"
  if [[ -n $before && $before != "$revision" ]] && supported "$home/releases/$before" && activate "$before"; then
    note "RESTORED $before"
    stop 'the new release was unhealthy. The previous release is running again'
  fi
  "$service" stop athenz-crm.service || true
  stop 'the new release was unhealthy and no compatible release could be restored. The service is stopped'
}

rollback() {
  local target before
  target=$(selected previous) before=$(selected current)
  [[ -n $target && $target != "$before" ]] || stop 'there is no previous release'
  verify "$home/releases/$target"
  supported "$home/releases/$target" || stop 'the database schema is too new for the previous release. Fix forward or restore'
  if activate "$target"; then choose previous "$before"; note "ROLLED_BACK $before to $target"; return; fi
  note "UNHEALTHY rollback $target"
  activate "$before" || true
  stop 'the previous release was unhealthy'
}

mkdir -p "$home"
if ! mkdir "$home/.lock" 2>/dev/null; then stop "another deployment is running, or remove $home/.lock after checking"; fi
trap 'rmdir "$home/.lock"' EXIT
case "${1:-}" in
  install) [[ $# == 2 ]] || stop 'name one release directory'; install_release "$2" ;;
  rollback) rollback ;;
  status) echo "current=$(selected current) previous=$(selected previous) oldest_code=$(selected oldest_code)"; tail -5 "$home/history" 2>/dev/null || true ;;
  *) echo 'Usage: deploy.sh install RELEASE_DIRECTORY|rollback|status' >&2; exit 2 ;;
esac
