#!/usr/bin/env bash
# Assemble and sign a release that already passed make release. The key never enters the repository or CI.
#   sign-release.sh PRIVATE_KEY OUTPUT_DIRECTORY
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $# == 2 && -r $1 ]] || { echo 'Usage: sign-release.sh PRIVATE_KEY OUTPUT_DIRECTORY' >&2; exit 2; }
[[ -z $(git status --porcelain) ]] || { echo 'Commit every change first' >&2; exit 1; }
revision=$(git rev-parse HEAD)
out=$2/$revision
[[ ! -e $out ]] || { echo 'This release already exists' >&2; exit 1; }
jars=(apps/api/target/crm-*.jar)
[[ ${#jars[@]} == 1 && -s ${jars[0]} ]] || { echo 'Build one packaged JAR first' >&2; exit 1; }
(cd apps/api/target && sha256sum -c --quiet SHA256SUMS)
for f in api web; do [[ -s .local/security/$f.cdx.json ]] || { echo 'Run scripts/security-scan.sh first' >&2; exit 1; }; done
schema=$(ls apps/api/src/main/resources/db/migration | sed -nE 's/^V([0-9]+)__.*/\1/p' | sort -n | tail -1)
oldest=$(sed -n 's/^oldest_code=//p' infra/deploy/compatibility)
[[ $oldest =~ ^[0-9]+$ && $oldest -le $schema ]] || { echo 'Invalid infra/deploy/compatibility' >&2; exit 1; }
mkdir -p "$out"
cp "${jars[0]}" "$out/crm.jar"
cp .local/security/api.cdx.json .local/security/web.cdx.json "$out/"
printf 'revision=%s\nschema=%s\noldest_code=%s\nbuilt=%s\n' "$revision" "$schema" "$oldest" "$(date -u +%FT%TZ)" > "$out/release"
(cd "$out" && sha256sum crm.jar api.cdx.json web.cdx.json release > SHA256SUMS)
openssl dgst -sha256 -sign "$1" -out "$out/SHA256SUMS.sig" "$out/SHA256SUMS"
echo "SIGNED $out"
