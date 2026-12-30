#!/usr/bin/env bash
# Keep erasures, opt-outs and closures through a restore. Run as the database administrator on the database host.
#   privacy-ledger.sh save FILE     write the current ledger: IDs and one-way digests, no names or addresses
#   privacy-ledger.sh replay FILE   apply it to a restored copy before the CRM starts there. Safe to repeat
set -euo pipefail
umask 077
[[ $# == 2 ]] || { echo 'Usage: privacy-ledger.sh save|replay FILE' >&2; exit 2; }
query() { psql -XAtq -w -d "${CRM_DATABASE:-crm}" -v ON_ERROR_STOP=1 "$@"; }
case "$1" in
  save)
    query -c 'select entry from privacy_ledger()' | tr -d '\r' > "$2.new"
    mv "$2.new" "$2"
    echo "LEDGER_SAVED entries=$(wc -l < "$2")" ;;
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
