#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }\"-Djava.io.tmpdir=$TMPDIR\""
cd apps/api
exec ./mvnw "-Dmaven.repo.local=$ATHENZ_TOOLING/maven-repository" "$@"
