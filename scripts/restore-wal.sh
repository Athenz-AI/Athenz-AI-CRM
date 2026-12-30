#!/usr/bin/env bash
# PostgreSQL restore_command: restore-wal.sh %f %p. A damaged segment stops recovery instead of ending it early.
set -euo pipefail
umask 077
source "$(dirname "${BASH_SOURCE[0]}")/backup-lib.sh"
need BACKUP_DIR; need BACKUP_CERT; need BACKUP_KEY
name=$1 target=$2 store=$BACKUP_DIR/${BACKUP_CLUSTER:-crm}/wal
[[ -e $store/$name.cms ]] || exit 1
# Exit codes above 125 abort recovery. Exit 1 would look like the end of the archive and silently lose data.
unseal < "$store/$name.cms" > "$target" 2>/dev/null || exit 200
[[ $(digest < "$target") == "$(cat "$store/$name.sha256")" ]] || exit 200
