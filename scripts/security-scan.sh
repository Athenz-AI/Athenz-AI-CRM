#!/usr/bin/env bash
# Secrets in Git history, known vulnerabilities in shipped dependencies, and static analysis. Any finding fails.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
bin=$ATHENZ_TOOLING/bin
mkdir -p "$bin" .local/security
fetch() { # name url sha256
  [[ -f $bin/$1 ]] && echo "$3  $bin/$1" | sha256sum -c --quiet - 2>/dev/null && return
  curl -fsSL --retry 3 -o "$bin/$1.part" "$2"
  echo "$3  $bin/$1.part" | sha256sum -c --quiet - || { rm -f "$bin/$1.part"; echo "Checksum mismatch for $1" >&2; exit 1; }
  mv "$bin/$1.part" "$bin/$1"
}
leaks=https://github.com/gitleaks/gitleaks/releases/download/v8.30.1
osv=https://github.com/google/osv-scanner/releases/download/v2.8.1
case "$(uname -sm)" in
  'Linux x86_64')
    fetch gitleaks.tar.gz "$leaks/gitleaks_8.30.1_linux_x64.tar.gz" 551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb
    tar -xzf "$bin/gitleaks.tar.gz" -C "$bin" gitleaks
    fetch osv-scanner "$osv/osv-scanner_linux_amd64" 57f5f728d1d2e5fe74c38e9e900d3ce707316b206360cfc3a798eb997d183b1f
    chmod +x "$bin/osv-scanner"; gitleaks=$bin/gitleaks scanner=$bin/osv-scanner ;;
  MINGW*x86_64|MSYS*x86_64)
    fetch gitleaks.zip "$leaks/gitleaks_8.30.1_windows_x64.zip" d29144deff3a68aa93ced33dddf84b7fdc26070add4aa0f4513094c8332afc4e
    python3 -I -c 'import sys,zipfile; zipfile.ZipFile(sys.argv[1]).extract("gitleaks.exe",sys.argv[2])' "$bin/gitleaks.zip" "$bin"
    fetch osv-scanner.exe "$osv/osv-scanner_windows_amd64.exe" aa70d283726977941ff7a0f227601f763b359b68d81f24e8514e7fe7b90809af
    gitleaks=$bin/gitleaks.exe scanner=$bin/osv-scanner.exe ;;
  *) echo 'Unsupported scanner platform' >&2; exit 1 ;;
esac
if [[ $(git rev-parse --is-shallow-repository) == true ]]; then echo 'NOTE: shallow checkout. Only the fetched commits are scanned for secrets.' >&2; fi
"$gitleaks" git . --log-opts='--all --full-history -m' --redact=100 --no-banner --log-level warn
echo 'No secrets found in the available history'
sbom=apps/api/target/classes/META-INF/sbom/application.cdx.json
[[ -s $sbom ]] || scripts/maven.sh -B -ntp -q process-resources
cp "$sbom" .local/security/api.cdx.json
(cd apps/web && npm sbom --sbom-format cyclonedx --omit dev) > .local/security/web.cdx.json
"$scanner" scan source -L .local/security/api.cdx.json -L .local/security/web.cdx.json
scripts/maven.sh -B -ntp -q -Panalysis compile spotbugs:check
echo 'SECURITY_SCAN_PASSED'
