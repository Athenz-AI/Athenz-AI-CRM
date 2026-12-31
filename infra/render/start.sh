#!/usr/bin/env bash
set -euo pipefail
export PORT=${PORT:-10000}
[[ "$PORT" =~ ^[0-9]{2,5}$ ]] && (( 10#$PORT >= 1024 && 10#$PORT < 65536 ))
[[ ${CRM_EDGE_TOKEN:-} =~ ^[0-9a-f]{64}$ ]] || { echo "CRM_EDGE_TOKEN must be a 64-character hex value" >&2; exit 1; }
export CRM_MANAGEMENT_PORT=8081
export SERVER_PORT=8080
umask 077
envsubst '${PORT} ${CRM_EDGE_TOKEN}' < nginx.conf.template > /tmp/athenz-nginx.conf
nginx -t -c /tmp/athenz-nginx.conf
java -Xms64m -Xmx256m -XX:ActiveProcessorCount=2 -jar crm.jar --spring.profiles.active=prod &
api=$!
nginx -c /tmp/athenz-nginx.conf -g 'daemon off;' &
proxy=$!
stop() {
    kill -TERM "$api" "$proxy" 2>/dev/null || true
    wait "$api" "$proxy" 2>/dev/null || true
}
trap stop EXIT
trap 'exit 143' TERM
trap 'exit 130' INT
wait -n "$api" "$proxy"
