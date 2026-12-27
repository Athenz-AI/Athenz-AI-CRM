#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p .local/objects
if [[ ! -e .env ]]; then
  set -C
  for name in POSTGRES_PASSWORD DB_PASSWORD MIGRATION_PASSWORD OIDC_SECRET DEMO_PASSWORD S3_ACCESS_KEY S3_SECRET_KEY; do
    value=$(openssl rand -hex 20)
    printf '%s=%s\n' "$name" "$value"
  done > .env
  printf 'LOCAL_UID=%s\nLOCAL_GID=%s\n' "$(id -u)" "$(id -g)" >> .env
fi
docker compose config --quiet
