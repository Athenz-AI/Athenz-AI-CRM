#!/usr/bin/env bash
# PostgreSQL archive_command: archive-wal.sh %p %f. Exit 0 only when the encrypted segment is stored.
set -euo pipefail
umask 077
source "$(dirname "${BASH_SOURCE[0]}")/backup-lib.sh"
need BACKUP_DIR; need BACKUP_CERT
source=$1 name=$2
[[ $name =~ ^[0-9A-F]{8}([0-9A-F]{16}([.][0-9A-F]{8}[.]backup)?|[.]history)$ ]] || fail 'unexpected WAL name'
target=$BACKUP_DIR/${BACKUP_CLUSTER:-crm}/wal
[[ -d $BACKUP_DIR ]] || fail 'backup directory unavailable'
mkdir -p "$target"
sum=$(digest < "$source")
if [[ -s $target/$name.cms ]]; then
  [[ $(cat "$target/$name.sha256") == "$sum" ]] && exit 0
  fail 'a different segment with this name is already archived'
fi
echo "$sum" > "$target/$name.sha256"
seal < "$source" > "$target/.$name.tmp"
flush "$target/.$name.tmp" "$target/$name.sha256"
mv "$target/.$name.tmp" "$target/$name.cms"
