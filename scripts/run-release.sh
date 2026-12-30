#!/usr/bin/env bash
# Started by systemd: run-release.sh current|next [arguments]
set -euo pipefail
home=${ATHENZ_HOME:-/opt/athenz}
revision=$(cat "$home/$1")
[[ $revision =~ ^[0-9a-f]{40}$ ]] || { echo 'No valid release selected' >&2; exit 1; }
exec java -XX:MaxRAMPercentage=70 -jar "$home/releases/$revision/crm.jar" "${@:2}"
