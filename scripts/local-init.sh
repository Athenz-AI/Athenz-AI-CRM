#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p .local/objects .local/keycloak-h2
if [[ ! -f .local/postgres/18/docker/PG_VERSION ]] &&
    docker volume inspect "${COMPOSE_PROJECT_NAME:-athenz-crm-local}_postgres-data" >/dev/null 2>&1; then
  echo 'Existing named database volume detected. Migrate it to .local/postgres before starting Compose.' >&2
  exit 1
fi
mkdir -p .local/postgres
chmod 0711 .local/postgres
if [[ ! -e .env ]]; then
  set -C
  for name in POSTGRES_PASSWORD DB_PASSWORD MIGRATION_PASSWORD OIDC_SECRET DEMO_PASSWORD S3_ACCESS_KEY S3_SECRET_KEY; do
    value=$(openssl rand -hex 20)
    printf '%s=%s\n' "$name" "$value"
  done > .env
  printf 'LOCAL_UID=%s\nLOCAL_GID=%s\n' "$(id -u)" "$(id -g)" >> .env
fi
docker compose config --quiet
