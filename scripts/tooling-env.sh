# Source from the repository root for local application and build commands.
export ATHENZ_TOOLING="$PWD/.local/tooling"
mkdir -p "$ATHENZ_TOOLING"/{maven,maven-repository,npm,playwright,tmp,cache}
export MAVEN_USER_HOME="$ATHENZ_TOOLING/maven"
export npm_config_cache="$ATHENZ_TOOLING/npm"
export PLAYWRIGHT_BROWSERS_PATH="$ATHENZ_TOOLING/playwright"
export TMPDIR="$ATHENZ_TOOLING/tmp"
export XDG_CACHE_HOME="$ATHENZ_TOOLING/cache"
