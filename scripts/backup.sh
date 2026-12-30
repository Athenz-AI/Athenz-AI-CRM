#!/usr/bin/env bash
# Encrypted physical backup of one PostgreSQL cluster. See infra/backup/README.md.
#   backup.sh base    take, encrypt and publish a base backup
#   backup.sh ship    copy new backups and WAL off the host with the BACKUP_OFFSITE command
#   backup.sh check   fail when a backup is late, incomplete or not archived
#   backup.sh prune   delete backups past retention, always keeping the newest two
set -euo pipefail
umask 077
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
source "$here/backup-lib.sh"
need BACKUP_DIR
cluster=${BACKUP_CLUSTER:-crm}
[[ $cluster =~ ^[a-z][a-z0-9-]*$ ]] || fail 'invalid cluster name'
root=$BACKUP_DIR/$cluster
[[ -d $BACKUP_DIR ]] || fail 'backup directory unavailable'
mkdir -p "$root/base" "$root/wal"
completed() { find "$root/base" -mindepth 2 -maxdepth 2 -name COMPLETE -printf '%h\n' | sort; }

base() {
  need BACKUP_CERT; need PGHOST; need PGUSER
  openssl x509 -in "$BACKUP_CERT" -noout -checkend 604800 >/dev/null || fail 'encryption certificate expired or expiring'
  export here BACKUP_CERT
  local stamp partial started
  stamp=$(date -u +%Y%m%dT%H%M%SZ)
  partial=$root/base/.partial-$stamp
  mkdir "$partial"
  # shellcheck disable=SC2064
  trap "rm -rf '$partial'" EXIT
  started=$(date +%s)
  # Nothing is written unencrypted. Separate authenticated chunks keep memory use bounded.
  pg_basebackup -D - -Ft -X fetch --checkpoint=fast --no-password -v 2>"$partial/log" | untranslated |
    tee >(tar -tf - > "$partial/files" 2>/dev/null && echo complete >> "$partial/files") | gzip -1 |
    split -b "${BACKUP_CHUNK:-64M}" -d -a 5 --filter='set -o pipefail; source "$here/backup-lib.sh"; seal > "$FILE"' - "$partial/part-" ||
    { grep -E 'error|FATAL' "$partial/log" | head -3 >&2; fail 'base backup'; }
  # The host cannot decrypt its own backup, so prove the stream was a whole archive before publishing it.
  for _ in {1..100}; do [[ $(tail -1 "$partial/files") == complete ]] && break; sleep 0.1; done
  [[ $(tail -1 "$partial/files") == complete ]] || fail 'unreadable archive stream'
  grep -qx 'backup_manifest' "$partial/files" && grep -qx 'global/pg_control' "$partial/files" || fail 'archive is missing required files'
  local lsn timeline
  read -r lsn timeline < <(sed -nE 's/.*log start point: ([0-9A-F]+\/[0-9A-F]+) on timeline ([0-9]+).*/\1 \2/p' "$partial/log")
  [[ -n ${timeline:-} ]] || fail 'missing WAL start point'
  local high=${lsn%/*} low=${lsn#*/}
  {
    echo "cluster=$cluster"
    echo "started=$started"
    echo "finished=$(date +%s)"
    printf 'first_wal=%08X%08X%08X\n' "$timeline" "0x$high" "$((0x$low / 16777216))"
  } > "$partial/manifest"
  rm "$partial/log" "$partial/files"
  (cd "$partial" && sha256sum manifest part-* > SHA256SUMS)
  sync
  mv "$partial" "$root/base/$stamp"
  trap - EXIT
  (cd "$root/base/$stamp" && sha256sum -c --quiet SHA256SUMS && date +%s > COMPLETE)
  if [[ -n ${BACKUP_OFFSITE:-} ]]; then ship; fi
  echo "BACKUP_OK $cluster $stamp $(du -sh "$root/base/$stamp" | cut -f1)"
}

# BACKUP_OFFSITE receives the cluster directory. It must add files without deleting or overwriting remote copies.
ship() {
  local began
  need BACKUP_OFFSITE
  began=$(date +%s)
  "$BACKUP_OFFSITE" "$root" || fail 'off-site copy'
  echo "$began" > "$root/SHIPPED"
}

check() {
  local latest age
  latest=$(completed | tail -1)
  [[ -n $latest ]] || fail 'no completed backup'
  age=$(($(date +%s) - $(cat "$latest/COMPLETE")))
  ((age <= ${BACKUP_MAX_AGE:-93600})) || fail "late: newest backup is $((age / 3600)) hours old"
  (cd "$latest" && sha256sum -c --quiet SHA256SUMS >/dev/null 2>&1) || fail 'newest backup is damaged'
  if [[ ${BACKUP_LOCAL_ONLY:-} != drill ]]; then
    need BACKUP_OFFSITE
    [[ -s $root/SHIPPED ]] || fail 'nothing has been copied off the host'
    (($(date +%s) - $(cat "$root/SHIPPED") <= ${SHIP_MAX_AGE:-1800})) || fail 'late: off-site copy'
  fi
  need PGHOST; need PGUSER
  local state
  state=$(psql -XAtq -w -d postgres -v ON_ERROR_STOP=1 -c "
    select case when current_setting('archive_mode')='off' then 'WAL archiving is off'
      when last_failed_time > coalesce(last_archived_time,'-infinity') then 'WAL archiving is failing'
      when exists (select from pg_ls_archive_statusdir() where name like '%.ready'
        and modification < now()-make_interval(secs=>${WAL_MAX_AGE:-600})) then 'WAL archiving is behind'
      else 'ok '||coalesce(last_archived_wal,'') end from pg_stat_archiver" | tr -d '\r') || fail 'database unavailable'
  [[ $state == ok* ]] || fail "$state"
  local wal=${state#ok }
  [[ -z $wal || -s $root/wal/$wal.cms ]] || fail 'archived WAL is missing from storage'
  # The monitor reads this file. Only its time is stored.
  date +%s > "$root/.CHECKED"
  chmod 644 "$root/.CHECKED"
  mv "$root/.CHECKED" "$root/CHECKED"
  echo "BACKUP_CURRENT $cluster age=${age}s"
}

prune() {
  local cutoff keep first
  cutoff=$(date -u -d "-${BACKUP_RETENTION_DAYS:-30} days" +%Y%m%dT%H%M%SZ)
  completed | head -n -2 | while read -r old; do
    if [[ $(basename "$old") < $cutoff ]]; then rm -rf -- "$old"; echo "PRUNED $(basename "$old")"; fi
  done
  keep=$(completed | head -1)
  [[ -n $keep ]] || return 0
  first=$(sed -n 's/^first_wal=//p' "$keep/manifest")
  [[ $first =~ ^[0-9A-F]{24}$ ]] || fail 'invalid manifest'
  # Segments older than the oldest retained base cannot be used by any restore. Keep timeline history.
  find "$root/wal" -maxdepth 1 -regextype posix-extended -regex '.*/[0-9A-F]{24}[.](cms|sha256)' -printf '%f\n' |
    while read -r file; do
      if [[ ${file:0:24} < $first ]]; then rm -- "$root/wal/$file"; fi
    done
}

case "${1:-}" in
  base|ship|check|prune) "$1" ;;
  *) echo 'Usage: backup.sh base|ship|check|prune' >&2; exit 2 ;;
esac
