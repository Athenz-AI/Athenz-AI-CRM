#!/usr/bin/env bash
# Keep erasures, opt-outs and closures through a restore. Run as the database administrator on the database host.
#   privacy-ledger.sh save DIR      write the current ledger: IDs and one-way digests, no names or addresses. Each change
#                                   gets a new file, because off-site copies never overwrite. The newest is complete
#   privacy-ledger.sh replay FILE   apply it to a restored copy before the CRM starts there. Safe to repeat
set -euo pipefail
umask 077
[[ $# == 2 ]] || { echo 'Usage: privacy-ledger.sh save DIR | replay FILE' >&2; exit 2; }
query() { psql -XAtq -w -d "${CRM_DATABASE:-crm}" -v ON_ERROR_STOP=1 "$@"; }
case "$1" in
  save)
    mkdir -p "$2"
    rm -f "${2:?}/.partial"
    query -c 'select entry from privacy_ledger()' | tr -d '\r' | LC_ALL=C sort > "$2/.partial"
    newest=$(find "$2" -maxdepth 1 -name '*.jsonl' | LC_ALL=C sort | tail -1)
    if [[ -n $newest ]] && cmp -s "$2/.partial" "$newest"; then
      rm -f "${2:?}/.partial"
      echo "LEDGER_CURRENT $(basename "$newest")"
    else
      name=$(date -u +%Y%m%dT%H%M%S%NZ).jsonl
      mv "$2/.partial" "$2/$name"
      echo "LEDGER_SAVED $name entries=$(wc -l < "$2/$name")"
    fi ;;
  replay)
    # Closures first, so nothing is reapplied to a workspace that is about to go. All entries commit together.
    {
      echo 'begin; create temp table ledger(entry jsonb) on commit drop;'
      echo '\copy ledger from stdin with (format csv, delimiter e'"'\x01'"', quote e'"'\x02'"')'
      cat "$2"
      echo '\.'
      echo "create temp table outcome on commit drop as select replay_privacy(entry) as result from (select entry from ledger order by entry->>'type'='closed' desc,entry->>'type'='erased' desc offset 0) x;"
      echo "select 'LEDGER_REPLAYED applied='||count(*) filter (where result='applied')||' present='||count(*) filter (where result='present')||' absent='||count(*) filter (where result='absent') from outcome; commit;"
    } | query | tr -d '\r' ;;
  *) exit 2 ;;
esac
