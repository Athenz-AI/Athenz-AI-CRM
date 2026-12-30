#!/usr/bin/env bash
# Representative load on a disposable database: 100 users in 20 workspaces of 10,000 leads, then 20 users in one of 100,000.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
source scripts/local-env.sh
password=$(sed -n 's/^POSTGRES_PASSWORD=//p' .env)
admin() { PGPASSWORD=$password "$1" -h 127.0.0.1 -p 5434 -U postgres "${@:2}"; }
db=crm_load_$(openssl rand -hex 6)
admin createdb -O crm_migrator "$db"
trap 'admin dropdb "$db"' EXIT
admin psql -Xq -d "$db" -v ON_ERROR_STOP=1 -c 'REVOKE ALL ON SCHEMA public FROM PUBLIC; GRANT USAGE ON SCHEMA public TO crm_app;
  ALTER DEFAULT PRIVILEGES FOR ROLE crm_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;'
export DB_URL="jdbc:postgresql://localhost:5434/$db"
scripts/maven.sh -B -ntp -q test '-Dtest=LocalData#migrated' >/dev/null
admin psql -Xq -d "$db" -f scripts/load-data.sql
admin psql -XAtq -d "$db" -c "select 'LOAD '||split_part(version(),' on ',1)||', shared_buffers '||current_setting('shared_buffers')||', '||count(*)||' leads' from leads"
echo "LOAD host: $(uname -sm), $(nproc) logical CPUs, $(java -version 2>&1 | head -1)"
if ! scripts/maven.sh -B -ntp test '-Dtest=LoadCheck' "-DargLine=-Dload.seconds=${LOAD_SECONDS:-20}" >.local/load.log 2>&1; then
  grep -E '^LOAD|LoadCheck' .local/load.log | cut -c1-200
  exit 1
fi
grep '^LOAD' .local/load.log
echo LOAD_TEST_PASSED
