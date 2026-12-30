#!/usr/bin/env bash
# Recovery drill. Copies the synthetic development databases into a disposable cluster, backs it up, destroys it and
# restores from the encrypted archive alone. Needs PostgreSQL 18 server programs, OpenSSL and the local stack.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
for tool in initdb pg_ctl pg_basebackup pg_verifybackup pg_dump psql openssl; do
  command -v "$tool" >/dev/null || { echo "Missing $tool. Put the PostgreSQL 18 server programs on PATH." >&2; exit 1; }
done
[[ $(postgres --version) == *' 18.'* ]] || { echo 'PostgreSQL 18 required' >&2; exit 1; }
dev() { PGPASSWORD=$(sed -n 's/^POSTGRES_PASSWORD=//p' .env) "$1" -h 127.0.0.1 -p 5434 -U postgres "${@:2}"; }
work=$(mktemp -d "$TMPDIR/drill.XXXXXXXX")
native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
work=$(native "$work")
cleanup() {
  local code=$?
  # Server logs hold only synthetic data, and only the drill's own archive and recovery errors are shown.
  if ((code)); then grep -hE 'BACKUP_FAILED|archive command|FATAL|restore_command' "$work"/*.log 2>/dev/null | tail -8 >&2 || true; fi
  for name in source latest moment damaged; do
    [[ -f $work/$name/postmaster.pid ]] && pg_ctl -D "$work/$name" -m immediate stop >/dev/null 2>&1 || true
  done
  rm -rf "$work"
  exit "$code"
}
trap cleanup EXIT
say() { printf '%s\n' "$*"; }
die() { echo "RESTORE_TEST_FAILED $*" >&2; exit 1; }

# The private key exists only for this drill. In production it never reaches the database host.
cat > "$work/cert.conf" <<'CONF'
[req]
distinguished_name = dn
prompt = no
[dn]
CN = restore-drill
CONF
openssl req -x509 -newkey rsa:3072 -nodes -days 30 -config "$work/cert.conf" -keyout "$work/key.pem" -out "$work/cert.pem" 2>/dev/null
export BACKUP_DIR=$work/store BACKUP_CERT=$work/cert.pem BACKUP_CLUSTER=crm BACKUP_CHUNK=1M BACKUP_LOCAL_ONLY=drill
mkdir "$BACKUP_DIR"
admin=$(openssl rand -hex 20) DB_PASSWORD=$(openssl rand -hex 20) MIGRATION_PASSWORD=$(openssl rand -hex 20) BACKUP_PASSWORD=$(openssl rand -hex 20)
export DB_PASSWORD MIGRATION_PASSWORD BACKUP_PASSWORD PGHOST=127.0.0.1
printf %s "$admin" > "$work/pw"
initdb -D "$work/source" -U postgres --pwfile="$work/pw" -A scram-sha-256 -E UTF8 --locale=C >/dev/null
rm "$work/pw"
cat >> "$work/source/postgresql.conf" <<CONF
listen_addresses = '127.0.0.1'
port = 55432
archive_mode = on
archive_timeout = 900
archive_command = 'bash "$(native "$PWD")/scripts/archive-wal.sh" "%p" "%f"'
CONF
sql() { PGPASSWORD=$admin psql -XAtq -v ON_ERROR_STOP=1 -U postgres -p "$1" -d "$2" "${@:3}" | tr -d '\r'; }
start() { pg_ctl -D "$work/$1" -l "$work/$1.log" -w -t 120 start >/dev/null 2>&1; }
start source || die 'source did not start'
sql 55432 postgres -c 'create database crm'
sql 55432 crm -f infra/docker/roles.sql
sql 55432 postgres -f infra/backup/role.sql
dev pg_dump -d crm | sql 55432 crm >/dev/null
databases=crm
if [[ $(dev psql -XAtq -d postgres -c "select count(*) from pg_database where datname='keycloak'" | tr -d '\r') == 1 ]]; then
  sql 55432 postgres -c 'create role keycloak nologin' -c 'create database keycloak owner keycloak'
  dev pg_dump -d keycloak --no-owner --no-privileges | sql 55432 keycloak >/dev/null
  databases='crm keycloak'
fi
say "Databases in the drill: $databases ($(sql 55432 postgres -c "select pg_size_pretty(sum(pg_database_size(datname))) from pg_database"))"

backup() { PGPASSWORD=$BACKUP_PASSWORD PGUSER=crm_backup PGPORT=55432 scripts/backup.sh "$1"; }
if PGPASSWORD=$BACKUP_PASSWORD psql -XAtq -U crm_backup -p 55432 -d crm -c 'select count(*) from leads' >/dev/null 2>&1; then
  die 'the backup role can read tenant data'
fi
if backup check 2>/dev/null; then die 'a missing backup was not reported'; fi
backup base
backup check
id=$(ls "$BACKUP_DIR/crm/base")

# Every row of every table, so counts, audit history and Flyway history are compared exactly.
fingerprint() {
  local db
  for db in $databases; do
    sql "$1" "$db" -c "select format('select %L||count(*)||%L||md5(coalesce(string_agg(md5(t::text),%L order by md5(t::text)),%L)) from %I.%I t',
        n.nspname||'.'||c.relname||' ',' ','','',n.nspname,c.relname)
      from pg_class c join pg_namespace n on n.oid=c.relnamespace
      where c.relkind='r' and n.nspname not in ('pg_catalog','information_schema') order by 1" > "$work/tables.sql"
    sed 's/$/;/' "$work/tables.sql" | sql "$1" "$db" | sed "s/^/$db /"
    sql "$1" "$db" -c "select 'policy',tablename,policyname,roles,cmd,md5(coalesce(qual,'')||coalesce(with_check,'')) from pg_policies order by 2,3" \
      -c "select 'rls',relname,relrowsecurity,relforcerowsecurity from pg_class where relkind='r' and relnamespace='public'::regnamespace order by 2" \
      -c "select 'function',p.oid::regprocedure,prosecdef,proacl from pg_proc p where pronamespace='public'::regnamespace order by 2" \
      -c "select 'role',rolname,rolsuper,rolbypassrls,rolreplication,rolcreaterole,rolcanlogin from pg_roles where rolname !~ '^pg_' order by 2"
  done
}
mark() { sql 55432 crm -c "insert into identities(issuer,subject) values ('https://drill.example.test','$1')"; }
present() { sql "$1" crm -c "select count(*) from identities where issuer='https://drill.example.test' and subject='$2'"; }
archived() {
  local segment
  segment=$(sql 55432 postgres -c 'select pg_walfile_name(pg_current_wal_lsn())')
  sql 55432 postgres -c 'select pg_switch_wal()' >/dev/null
  for _ in {1..60}; do [[ -s $BACKUP_DIR/crm/wal/$segment.cms ]] && return; sleep 0.5; done
  die 'WAL was not archived'
}
mark before; sleep 1.2
moment=$(sql 55432 postgres -c "select to_char(clock_timestamp() at time zone 'utc','YYYY-MM-DD HH24:MI:SS.US')||'+00'"); sleep 1.2
mark after; archived
fingerprint 55432 > "$work/expected"
mark lost
lost=$(sql 55432 postgres -c 'select extract(epoch from clock_timestamp())')
pg_ctl -D "$work/source" -m immediate stop >/dev/null 2>&1
mv "$work/source" "$work/gone"

export BACKUP_KEY=$work/key.pem
began=$(date +%s.%N)
scripts/restore.sh "$id" "$work/latest" 55433
start latest || die 'restored cluster did not start'
for _ in {1..240}; do [[ $(sql 55433 postgres -c 'select pg_is_in_recovery()') == f ]] && break; sleep 0.25; done
[[ $(sql 55433 postgres -c 'select pg_is_in_recovery()') == f ]] || die 'recovery did not finish'
replayed=$(sql 55433 postgres -c 'select extract(epoch from pg_last_xact_replay_timestamp())')
fingerprint 55433 > "$work/actual"
cmp "$work/expected" "$work/actual" || { diff "$work/expected" "$work/actual" | head -5 >&2; die 'restored content differs'; }
[[ $(present 55433 after) == 1 && $(present 55433 lost) == 0 ]] || die 'unexpected recovery point'
say "Compared $(grep -cE '^(crm|keycloak) ' "$work/expected") tables, $(grep -c '^policy' "$work/expected") policies and $(grep -c '^role' "$work/expected") roles"
[[ $(sql 55433 crm -c "select count(*) from pg_class c where relkind='r' and relnamespace='public'::regnamespace
  and relname<>'flyway_schema_history' and not (relrowsecurity and relforcerowsecurity)") == 0 ]] || die 'forced RLS is missing'
[[ $(sql 55433 crm -c "select count(*) from pg_roles where rolname in ('crm_app','crm_migrator') and (rolsuper or rolbypassrls or rolreplication)") == 0 ]] || die 'unsafe role'
[[ $(sql 55433 crm -c 'select bool_and(success) from flyway_schema_history') == t ]] || die 'migration history'
app() { PGPASSWORD=$DB_PASSWORD psql -XAtq -v ON_ERROR_STOP=1 -U crm_app -p 55433 -d crm "$@" | tr -d '\r'; }
[[ $(app -c 'select count(*) from leads') == 0 ]] || die 'leads are readable without a workspace'
read -r tenant actor own < <(sql 55433 crm -F ' ' -c "select l.tenant_id,m.actor,count(*) from leads l join members m
  on m.tenant_id=l.tenant_id and m.role='OWNER' and m.status='ACTIVE' group by 1,2 order by 3 desc,1 limit 1")
seen=$(app -F ' ' -c "select set_config('crm.tenant','$tenant',false),set_config('crm.actor','$actor',false)" \
  -c "select count(*),count(*) filter (where tenant_id<>'$tenant') from leads" | tail -1)
[[ $own -gt 0 && $seen == "$own 0" ]] || die 'tenant isolation'
[[ $(sql 55433 postgres -c 'show archive_mode') == off ]] || die 'restored copy can write to the archive'
finished=$(date +%s.%N)

scripts/restore.sh "$id" "$work/moment" 55434 "$moment"
start moment || die 'point-in-time cluster did not start'
for _ in {1..240}; do [[ $(sql 55434 postgres -c 'select pg_is_in_recovery()') == f ]] && break; sleep 0.25; done
[[ $(present 55434 before) == 1 && $(present 55434 after) == 0 ]] || die 'point-in-time recovery'

# Privacy replay: erase one person, opt another out and close a workspace on the newest copy, then apply its ledger to the
# older point-in-time copy, which still holds all three.
read -r t who person < <(sql 55433 crm -F ' ' -c "select l.tenant_id,m.actor,l.id from leads l join members m on m.tenant_id=l.tenant_id and m.role='OWNER' and m.status='ACTIVE'
  where l.erased_at is null and l.merged_at is null and l.email_key<>'' order by l.id limit 1")
read -r t2 who2 refused < <(sql 55433 crm -F ' ' -c "select l.tenant_id,m.actor,l.id from leads l join members m on m.tenant_id=l.tenant_id and m.role='OWNER' and m.status='ACTIVE'
  where l.tenant_id<>'$t' and l.merged_at is null and l.email_key<>'' and not exists (select from outreach_suppressions s where s.tenant_id=l.tenant_id) order by l.id limit 1")
read -r t3 who3 < <(sql 55433 crm -F ' ' -c "select m.tenant_id,m.actor from members m where m.role='OWNER' and m.status='ACTIVE' and m.tenant_id not in ('$t','$t2') and exists (select from leads l where l.tenant_id=m.tenant_id) order by 1 limit 1")
address=$(sql 55434 crm -c "select email_key from leads where id='$person'")
sql 55433 crm >/dev/null <<SQL
begin; select set_config('crm.tenant','$t',true),set_config('crm.actor','$who',true),set_config('crm.request',gen_random_uuid()::text,true); select erase_person('leads','$person'); commit;
begin; select set_config('crm.tenant','$t2',true),set_config('crm.actor','$who2',true),set_config('crm.request',gen_random_uuid()::text,true);
insert into outreach_events(tenant_id,operation,lead_id,channel,reason,actor,request_id) values ('$t2','OPTED_OUT','$refused','EMAIL','Drill','$who2',gen_random_uuid()); commit;
begin; select set_config('crm.tenant','$t3',true),set_config('crm.actor','$who3',true),set_config('crm.request',gen_random_uuid()::text,true); select purge_workspace('$t3',now()); commit;
SQL
PGPASSWORD=$admin PGPORT=55433 PGUSER=postgres scripts/privacy-ledger.sh save "$work/ledgers"
PGPASSWORD=$admin PGPORT=55433 PGUSER=postgres scripts/privacy-ledger.sh save "$work/ledgers" | grep -q LEDGER_CURRENT || die 'an unchanged ledger was written again'
ledger=$(find "$work/ledgers" -name '*.jsonl' | sort | tail -1)
if grep -qF "$address" "$ledger"; then die 'the ledger contains an address'; fi
[[ $(sql 55434 crm -c "select count(*) from leads where id='$person' and erased_at is null") == 1 ]] || die 'the older copy should still hold the person'
PGPASSWORD=$admin PGPORT=55434 PGUSER=postgres scripts/privacy-ledger.sh replay "$ledger"
[[ $(sql 55434 crm -c "select name from leads where id='$person'") == 'Erased person' ]] || die 'the erasure was not reapplied'
[[ $(sql 55434 crm -c "select count(*) from workspaces where tenant_id='$t3'") == 0 ]] || die 'the closed workspace came back'
[[ $(sql 55434 crm -c "select set_config('crm.tenant','$t2',false)" -c "select outreach_blocked('leads','$refused')" | tail -1) == t ]] || die 'the opt-out was not reapplied'
PGPASSWORD=$admin PGPORT=55434 PGUSER=postgres scripts/privacy-ledger.sh replay "$ledger" | grep -q 'applied=0' || die 'a second replay changed something'
say 'Erasures, opt-outs and workspace closures were reapplied to an older copy'

# Failures must be loud: damaged data, damaged WAL, a missing chunk, a wrong key and an existing target.
refused() { if scripts/restore.sh "$id" "$work/damaged" 55435 >/dev/null 2>&1; then die "$1 was accepted"; fi; rm -rf "$work/damaged"; }
flip() { python3 -c 'import sys; p=sys.argv[1]; d=bytearray(open(p,"rb").read()); d[len(d)//2]^=1; open(p,"wb").write(d)' "$1"; }
part=$BACKUP_DIR/crm/base/$id/part-00000
cp "$part" "$work/part"; cp "$BACKUP_DIR/crm/base/$id/SHA256SUMS" "$work/sums"
flip "$part"; refused 'a damaged backup'
(cd "$BACKUP_DIR/crm/base/$id" && sha256sum manifest part-* > SHA256SUMS); refused 'tampering with matching checksums'
rm "$part"; refused 'a missing chunk'
cp "$work/part" "$part"; cp "$work/sums" "$BACKUP_DIR/crm/base/$id/SHA256SUMS"
openssl genrsa -out "$work/other.pem" 3072 2>/dev/null
BACKUP_KEY=$work/other.pem refused 'the wrong key'
if scripts/restore.sh "$id" "$work/latest" 55435 >/dev/null 2>&1; then die 'an existing target was overwritten'; fi
newest=$(ls "$BACKUP_DIR"/crm/wal/*.cms | grep -E '/[0-9A-F]{24}[.]cms$' | sort | tail -1)
flip "$newest"
scripts/restore.sh "$id" "$work/damaged" 55435 >/dev/null
if start damaged && [[ $(sql 55435 postgres -c 'select pg_is_in_recovery()' 2>/dev/null) == f ]]; then die 'damaged WAL was skipped silently'; fi
kept=$(cat "$BACKUP_DIR/crm/base/$id/COMPLETE")
echo 1 > "$BACKUP_DIR/crm/base/$id/COMPLETE"
if backup check 2>/dev/null; then die 'a late backup was not reported'; fi
echo "$kept" > "$BACKUP_DIR/crm/base/$id/COMPLETE"
if BACKUP_LOCAL_ONLY='' backup check 2>/dev/null; then die 'a missing off-site copy was not reported'; fi

# Pruning keeps the newest two backups however old they are, and every WAL segment they need.
old=$work/old/crm
for n in 1 2 3 4; do
  mkdir -p "$old/base/2020010${n}T000000Z" "$old/wal"
  printf 'first_wal=00000001000000000000000%s\n' "$n" > "$old/base/2020010${n}T000000Z/manifest"
  echo 1 > "$old/base/2020010${n}T000000Z/COMPLETE"
  touch "$old/wal/00000001000000000000000$n.cms" "$old/wal/00000001000000000000000$n.sha256"
done
touch "$old/wal/00000001.history.cms"
BACKUP_DIR=$work/old scripts/backup.sh prune >/dev/null
[[ $(cd "$old" && ls base wal | tr '\n' ' ') == 'base: 20200103T000000Z 20200104T000000Z  wal: 00000001.history.cms 000000010000000000000003.cms 000000010000000000000003.sha256 000000010000000000000004.cms 000000010000000000000004.sha256 ' ]] ||
  die 'pruning removed or kept the wrong files'
python3 - "$began" "$finished" "$lost" "$replayed" <<'PY'
import sys
began,finished,lost,replayed=map(float,sys.argv[1:])
print(f'Recovery time {finished-began:.1f} s (target 14400 s). Data gap {lost-replayed:.1f} s (target 3600 s).')
if finished-began>14400 or lost-replayed>3600: sys.exit('Recovery target missed')
PY
say 'RESTORE_TEST_PASSED'
