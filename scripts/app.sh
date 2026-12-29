#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
source scripts/local-env.sh
mkdir -p .local
if [[ "$1" == test-e2e && ${CRM_PACKAGED:-} == true ]]; then
  export CRM_GOOGLE_LOGIN=false
  export SERVER_PORT=5174 PLAYWRIGHT_BASE_URL=http://localhost:5174
fi
if curl -s --max-time 2 http://127.0.0.1:$SERVER_PORT -o /dev/null; then
  echo "Port $SERVER_PORT already in use. Stop the development API before verification." >&2
  exit 1
fi
java "-Djava.io.tmpdir=$TMPDIR" -jar apps/api/target/crm-*.jar >.local/server.log 2>&1 &
api=$!
trap 'kill "$api" 2>/dev/null || true; wait "$api" || true' EXIT
for attempt in {1..90}; do
  kill -0 "$api" || { echo 'API exited, inspect .local/server.log' >&2; exit 1; }
  if curl -fs --max-time 2 http://127.0.0.1:$SERVER_PORT/actuator/health/readiness | grep -q '"UP"'; then
    cd apps/web
    unset DB_PASSWORD OIDC_SECRET MIGRATION_PASSWORD
    case "$1" in
      dev) unset DEMO_PASSWORD; npm run dev ;;
      test-e2e) npm run test:e2e ;;
      *) exit 2 ;;
    esac
    exit 0
  fi
  sleep 1
done
echo "Readiness timed out. Inspect .local/server.log" >&2
exit 1
