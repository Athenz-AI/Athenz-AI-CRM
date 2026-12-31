#!/usr/bin/env bash
set -euo pipefail
export KC_HOSTNAME="${KC_HOSTNAME:-${RENDER_EXTERNAL_URL:?Set the Keycloak public HTTPS URL}}"
export KC_HTTP_PORT=${PORT:-10000}
export JAVA_OPTS_KC_HEAP="-Xms96m -Xmx220m"
exec /opt/keycloak/bin/kc.sh start --optimized --http-enabled=true --proxy-headers=xforwarded \
  --cache=local --db-pool-initial-size=1 --db-pool-min-size=1 --db-pool-max-size=4 \
  --http-pool-max-threads=12
