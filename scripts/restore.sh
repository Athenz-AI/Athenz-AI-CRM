#!/usr/bin/env bash
# Restore a backup into a NEW directory. It never touches a running or existing cluster.
#   restore.sh BACKUP_ID NEW_DATA_DIRECTORY PORT [RECOVERY_TARGET_TIME]
set -euo pipefail
umask 077
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
source "$here/backup-lib.sh"
[[ $# -ge 3 ]] || { echo 'Usage: restore.sh BACKUP_ID NEW_DATA_DIRECTORY PORT [RECOVERY_TARGET_TIME]' >&2; exit 2; }
need BACKUP_DIR; need BACKUP_CERT; need BACKUP_KEY
id=$1 data=$2 port=$3 moment=${4:-}
[[ $id =~ ^[0-9]{8}T[0-9]{6}Z$ && $port =~ ^[0-9]+$ ]] || fail 'invalid arguments'
[[ -z $moment || $moment =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}\ [0-9:.]+[+-][0-9:]+$ ]] || fail 'use a target time with a UTC offset'
from=$BACKUP_DIR/${BACKUP_CLUSTER:-crm}/base/$id
[[ -s $from/COMPLETE ]] || fail 'backup is incomplete'
[[ ! -e $data ]] || fail 'target already exists. Choose a new directory'
(cd "$from" && sha256sum -c --quiet SHA256SUMS >/dev/null 2>&1) || fail 'checksum mismatch'
[[ $(find "$from" -name 'part-*' | wc -l) == "$(grep -c ' [*]\?part-' "$from/SHA256SUMS")" ]] || fail 'unexpected chunks'
mkdir -p "$data"
chmod 700 "$data"
for part in "$from"/part-*; do unseal < "$part" || exit 1; done | gzip -dc | tar -xf - -C "$data" || fail 'decrypt or unpack'
pg_verifybackup --no-parse-wal --quiet "$data" || fail 'file verification'
# Local connections only, on a separate port. The copy must never write into the source archive.
cat >> "$data/postgresql.auto.conf" <<CONF
listen_addresses = '127.0.0.1'
port = $port
archive_mode = off
archive_command = ''
primary_conninfo = ''
restore_command = 'bash "$here/restore-wal.sh" "%f" "%p"'
recovery_target_timeline = 'latest'
CONF
if [[ -n $moment ]]; then
  printf "recovery_target_time = '%s'\nrecovery_target_action = 'promote'\n" "$moment" >> "$data/postgresql.auto.conf"
fi
touch "$data/recovery.signal"
echo "RESTORE_READY $id"
