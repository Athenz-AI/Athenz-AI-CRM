#!/usr/bin/env bash
# Rehearse staging on this machine: TLS PostgreSQL, production-mode Keycloak, a stand-in tunnel and the packaged JAR,
# installed with deploy.sh. Then break things. Needs PostgreSQL 18 programs, KEYCLOAK_HOME (26.8.4), a packaged JAR
# and Chromium. This does not replace staging: there is no systemd, Cloudflare, real network or second machine here.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
: "${KEYCLOAK_HOME:?Set KEYCLOAK_HOME to an unpacked Keycloak 26.8.4}"
for tool in initdb pg_ctl psql openssl keytool node java; do command -v "$tool" >/dev/null || { echo "Missing $tool" >&2; exit 1; }; done
jar=(apps/api/target/crm-*.jar)
[[ -s ${jar[0]} ]] || { echo 'Run make release first' >&2; exit 1; }
native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
work=$(native "$(mktemp -d "$TMPDIR/staging.XXXXXXXX")")
[[ -d $work && $work == */staging.???????? ]] || { echo 'No work directory' >&2; exit 1; }
root=${work#[A-Z]:} # PostgreSQL's CA path must start with a slash.
export WORK=$work ATHENZ_HOME=$work/athenz ATHENZ_SETTINGS=$work/etc ATHENZ_MANAGEMENT=http://127.0.0.1:18081 ATHENZ_SYSTEMCTL=$work/systemctl
export BACKUP_MARKER=$work/CHECKED
mkdir -p "$work"/{athenz,etc,kc}
finish() {
  local code=$?
  bash "$work/drill" stop-all >/dev/null 2>&1 || true
  if ((code)); then
    grep -hE '"level":"ERROR"|Required configuration|Unsafe|Exception:' "$work/crm.log" 2>/dev/null | cut -c1-300 | tail -5 >&2 || true
    grep -hE ' ERROR ' "$work/keycloak.log" 2>/dev/null | cut -c1-250 | tail -5 >&2 || true
  fi
  # Remove only the directory mktemp created above.
  if [[ -d ${work:?} && $work == */staging.???????? ]]; then rm -rf -- "${work:?}"; fi
  exit "$code"
}
trap finish EXIT
die() { echo "REHEARSAL_FAILED $*" >&2; exit 1; }
ok() { echo "ok $*"; }
secret() { openssl rand -hex 24; }

cat > "$work/cert.conf" <<'CONF'
[req]
distinguished_name = dn
x509_extensions = ext
prompt = no
[dn]
CN = example.test
[ext]
subjectAltName = DNS:db.example.test,DNS:id.example.test,DNS:crm.example.test
basicConstraints = critical,CA:true
CONF
openssl req -x509 -newkey rsa:2048 -nodes -days 30 -config "$work/cert.conf" -keyout "$work/key.pem" -out "$work/cert.pem" 2>/dev/null
keytool -importcert -noprompt -alias rehearsal -keystore "$work/trust" -storepass changeit -file "$work/cert.pem" 2>/dev/null
echo '127.0.0.1 db.example.test id.example.test crm.example.test localhost' > "$work/hosts"

export DB_PASSWORD MIGRATION_PASSWORD PGPASSWORD PGHOST=127.0.0.1 PGPORT=55440 PGUSER=postgres
DB_PASSWORD=$(secret) MIGRATION_PASSWORD=$(secret) PGPASSWORD=$(secret)
kcdb=$(secret) oidc=$(secret)
printf %s "$PGPASSWORD" > "$work/admin-password"
initdb -D "$work/pg" -U postgres --pwfile="$work/admin-password" -A scram-sha-256 -E UTF8 --locale=C >/dev/null
: > "$work/admin-password"
cp "$work/cert.pem" "$work/pg/server.crt"; cp "$work/key.pem" "$work/pg/server.key"; chmod 600 "$work/pg/server.key"
printf "listen_addresses='127.0.0.1'\nport=55440\nssl=on\n" >> "$work/pg/postgresql.conf"

# Stands in for systemd and for the outages. Each service gets only its own settings file.
cat > "$work/drill" <<'DRILL'
set -uo pipefail
: "${WORK:?}"
alive() { [[ -s $WORK/$1.pid ]] && kill -0 "$(cat "$WORK/$1.pid")" 2>/dev/null; }
halt() {
  if alive "$1"; then
    kill "$(cat "$WORK/$1.pid")" 2>/dev/null
    for _ in {1..60}; do alive "$1" || break; sleep 0.5; done
    if alive "$1"; then kill -9 "$(cat "$WORK/$1.pid")"; fi
  fi
  : > "$WORK/$1.pid"
}
jvm="-Djdk.net.hosts.file=$WORK/hosts -Djavax.net.ssl.trustStore=$WORK/trust -Djavax.net.ssl.trustStorePassword=changeit"
crm() {
  (set -a; . "$ATHENZ_SETTINGS/runtime.env"; set +a; unset MIGRATION_PASSWORD PGPASSWORD
   JAVA_TOOL_OPTIONS="$jvm" exec bash scripts/run-release.sh current --spring.profiles.active=prod) >>"$WORK/crm.log" 2>&1 </dev/null &
  echo $! > "$WORK/crm.pid"
}
until_ok() { for _ in {1..150}; do eval "$1" >/dev/null 2>&1 && return 0; sleep 1; done; echo "timed out: $2" >&2; return 1; }
ready='curl -fs --max-time 2 http://127.0.0.1:18081/actuator/health/readiness | grep -q UP'
case "$1" in
  crm-restart) halt crm; crm ;;
  crm-stop) halt crm ;;
  migrate) (set -a; . "$ATHENZ_SETTINGS/migrate.env"; set +a; JAVA_TOOL_OPTIONS="$jvm" exec bash scripts/run-release.sh next --migrate) >>"$WORK/migrate.log" 2>&1 ;;
  restart) halt crm; crm; until_ok "$ready" 'CRM restart' ;;
  database-up) pg_ctl -D "$WORK/pg" -l "$WORK/pg.log" -w start >/dev/null 2>&1; if alive crm; then until_ok "$ready" 'database recovery'; fi ;;
  database-down) pg_ctl -D "$WORK/pg" -m immediate stop >/dev/null 2>&1; until_ok '! curl -fs --max-time 8 http://127.0.0.1:18081/actuator/health/readiness' 'readiness to fail' ;;
  identity-down) halt keycloak ;;
  identity-up)
    (. "$WORK/kc/env"; exec bash "$WORK/kc/dist/bin/kc.sh" start --http-enabled=false) >>"$WORK/keycloak.log" 2>&1 </dev/null &
    echo $! > "$WORK/keycloak.pid"
    until_ok 'curl -fsk --max-time 3 --resolve id.example.test:18443:127.0.0.1 https://id.example.test:18443/realms/master' Keycloak ;;
  stop-all) halt crm; halt keycloak; halt tunnel; pg_ctl -D "$WORK/pg" -m immediate stop ;;
esac
DRILL
cat > "$ATHENZ_SYSTEMCTL" <<'STUB'
#!/usr/bin/env bash
case "$1 $2" in
  'restart athenz-crm.service') exec bash "$WORK/drill" crm-restart ;;
  'stop athenz-crm.service') exec bash "$WORK/drill" crm-stop ;;
  'start athenz-migrate.service') exec bash "$WORK/drill" migrate ;;
  *) exit 1 ;;
esac
STUB
chmod +x "$ATHENZ_SYSTEMCTL"
drill() { bash "$work/drill" "$1"; }
drill database-up
psql -Xq -d postgres -v ON_ERROR_STOP=1 -c 'create database crm' -c "create role keycloak login password '$kcdb'" -c 'create database keycloak owner keycloak'
psql -Xq -d crm -v ON_ERROR_STOP=1 -f infra/docker/roles.sql

# Copy the program without any local data it may hold.
mkdir "$work/kc/dist"
for part in bin conf lib providers themes; do cp -r "$KEYCLOAK_HOME/$part" "$work/kc/dist/$part"; done
mkdir -p "$work/kc/dist/themes/athenz"; cp -r infra/docker/athenz/. "$work/kc/dist/themes/athenz/"
export KC_ADMIN_CLIENT=setup KC_ADMIN_SECRET; KC_ADMIN_SECRET=$(secret)
cat > "$work/kc/env" <<CONF
unset MIGRATION_PASSWORD PGPASSWORD DB_PASSWORD
export KC_DB=postgres KC_DB_URL=jdbc:postgresql://127.0.0.1:55440/keycloak KC_DB_USERNAME=keycloak KC_DB_PASSWORD=$kcdb
export KC_HOSTNAME=https://id.example.test:18443 KC_HTTPS_PORT=18443 KC_HTTP_HOST=127.0.0.1 KC_HTTP_MANAGEMENT_PORT=18444 KC_HTTPS_CERTIFICATE_FILE='$work/cert.pem' KC_HTTPS_CERTIFICATE_KEY_FILE='$work/key.pem'
export KC_BOOTSTRAP_ADMIN_CLIENT_ID=setup KC_BOOTSTRAP_ADMIN_CLIENT_SECRET=$KC_ADMIN_SECRET
CONF
drill identity-up || die 'Keycloak did not start'
ok 'Keycloak runs in production mode on its own PostgreSQL database'
cat > "$work/identity.json" <<CONF
{"url":"https://id.example.test:18443","realm":"crm","crm_origin":"https://crm.example.test:18445","theme":"athenz","ca":"$work/cert.pem",
 "resolve":{"id.example.test":"127.0.0.1"},"allow_test_users":true,"smtp":{"host":"127.0.0.1","port":"2525","from":"login@example.test"}}
CONF
export IDENTITY_CONFIG=$work/identity.json CRM_OIDC_SECRET=$oidc SMTP_PASSWORD=
identity() { python3 -I scripts/identity.py "$1" "$IDENTITY_CONFIG"; }
if identity check >/dev/null; then die 'a missing realm passed the check'; fi
identity apply || die 'identity apply'
identity apply >/dev/null || die 'second identity apply'
ok 'the realm is created and a second run is safe'
cat > "$work/users.py" <<'PY'
import importlib.util, json, os, sys
spec = importlib.util.spec_from_file_location('identity', 'scripts/identity.py'); m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
config = json.load(open(os.environ['IDENTITY_CONFIG'])); m.resolve(config['resolve']); kc = m.Keycloak(config)
if sys.argv[1] == 'users':
    for name in ('owner', 'member', 'fresh'):
        credentials = [dict(type='password', value=os.environ['SMOKE_PASSWORD'], temporary=False)]
        if name != 'fresh':
            credentials.append(dict(type='otp', secretData=json.dumps(dict(value=f'synthetic-{name}-key-1')),
                credentialData=json.dumps(dict(subType='totp', digits=6, counter=0, period=30, algorithm='HmacSHA1'))))
        kc.admin('POST', '/users', dict(username=name, email=name + '@smoke.example.test', firstName='Smoke', lastName=name, enabled=True, emailVerified=True, credentials=credentials))
else:  # Weaken two settings the way a hurried administrator might.
    kc.admin('PUT', '', dict(registrationAllowed=True, bruteForceProtected=False))
PY
export SMOKE_PASSWORD; SMOKE_PASSWORD=$(secret)
python3 -I "$work/users.py" weaken
if identity check > "$work/differs"; then die 'weakened settings passed the check'; fi
grep -q registrationAllowed "$work/differs" && grep -q bruteForceProtected "$work/differs" || die 'the check missed a weakened setting'
identity apply >/dev/null; python3 -I "$work/users.py" users
ok 'weakened identity settings are reported and repaired'

cat > "$ATHENZ_SETTINGS/runtime.env" <<CONF
APP_ORIGIN=https://crm.example.test:18445
OIDC_ISSUER=https://id.example.test:18443/realms/crm
OIDC_SECRET=$oidc
DB_URL='jdbc:postgresql://db.example.test:55440/crm?sslmode=verify-full&sslrootcert=$root/cert.pem'
DB_PASSWORD=$DB_PASSWORD
CRM_WORKSPACE_CREATORS=owner@smoke.example.test
SERVER_PORT=18080
CRM_MANAGEMENT_PORT=18081
CONF
cat > "$ATHENZ_SETTINGS/migrate.env" <<CONF
DB_URL='jdbc:postgresql://db.example.test:55440/crm?sslmode=verify-full&sslrootcert=$root/cert.pem'
MIGRATION_PASSWORD=$MIGRATION_PASSWORD
CONF
openssl genrsa -out "$work/release.key" 3072 2>/dev/null
openssl rsa -in "$work/release.key" -pubout -out "$ATHENZ_SETTINGS/release.pub" 2>/dev/null
schema=$(ls apps/api/src/main/resources/db/migration | sed -nE 's/^V([0-9]+)__.*/\1/p' | sort -n | tail -1)
oldest=$(sed -n 's/^oldest_code=//p' infra/deploy/compatibility)
forty() { printf "$1%.0s" {1..40}; }
make_release() { # digit schema oldest_code jar
  local out=$work/$1; mkdir -p "$out"
  cp "$4" "$out/crm.jar"; echo '{}' > "$out/api.cdx.json"; echo '{}' > "$out/web.cdx.json"
  printf 'revision=%s\nschema=%s\noldest_code=%s\nbuilt=rehearsal\n' "$(forty "$1")" "$2" "$3" > "$out/release"
  (cd "$out" && sha256sum crm.jar api.cdx.json web.cdx.json release > SHA256SUMS)
  openssl dgst -sha256 -sign "$work/release.key" -out "$out/SHA256SUMS.sig" "$out/SHA256SUMS"
}
deploy() { bash scripts/deploy.sh "$@"; }
refused() { local text; if text=$(deploy install "$work/$1" 2>&1); then die "$2 was installed"; fi; grep -q "$3" <<<"$text" || die "$2: $text"; }
echo 'not a jar' > "$work/broken.jar"
make_release a "$schema" "$oldest" "${jar[0]}"; make_release b "$schema" "$oldest" "${jar[0]}"
make_release c "$schema" "$oldest" "${jar[0]}"; make_release d 10 5 "${jar[0]}"; make_release e "$schema" "$oldest" "$work/broken.jar"
echo tampered >> "$work/c/crm.jar"
refused c 'a tampered release' 'do not match'
(cd "$work/c" && sha256sum crm.jar api.cdx.json web.cdx.json release > SHA256SUMS); refused c 'a re-hashed release' 'signature is not valid'
deploy install "$work/a" >"$work/out" 2>&1 || die "first install: $(tail -2 "$work/out") $(tail -2 "$work/migrate.log")"
ok 'a signed release installs on an empty database, and tampered releases are refused'
refused b 'a release without a recent backup' 'no verified backup'
date +%s > "$BACKUP_MARKER"
deploy install "$work/b" >/dev/null || die 'upgrade'
refused d 'a release older than the database allows' 'schema is too new'
refused e 'a broken release' 'The previous release is still running'
curl -fs http://127.0.0.1:18081/actuator/health/readiness | grep -q UP || die 'a failed migration stopped the running release'
[[ $(deploy status | head -1) == "current=$(forty b) previous=$(forty a) oldest_code=$oldest" ]] || die 'status after the failed upgrade'
# A release that migrates but never becomes ready must be replaced by the previous one.
make_release f "$schema" "$oldest" "${jar[0]}"
sed -i 's/^OIDC_ISSUER=/#OIDC_ISSUER=/' "$ATHENZ_SETTINGS/runtime.env"
(sleep 60; sed -i 's/^#OIDC_ISSUER=/OIDC_ISSUER=/' "$ATHENZ_SETTINGS/runtime.env") &
refused f 'an unhealthy release' 'previous release is running again'
wait $!
[[ $(deploy status | head -1) == "current=$(forty b) previous=$(forty a)"* ]] || die 'status after the unhealthy release'
deploy rollback >/dev/null || die 'rollback'
[[ $(deploy status | head -1) == "current=$(forty a) previous=$(forty b)"* ]] || die 'status after rollback'
ok 'upgrade, automatic recovery from failed releases, schema protection and manual rollback'

cat > "$work/tunnel.mjs" <<'JS'
// Stands in for cloudflared: TLS outside, plain HTTP to loopback, health paths blocked, visitor address overwritten.
import { readFileSync } from "node:fs"; import http from "node:http"; import https from "node:https";
https.createServer({ key: readFileSync(process.env.WORK + "/key.pem"), cert: readFileSync(process.env.WORK + "/cert.pem") }, (req, res) => {
  if (/^\/actuator(\/.*)?$/.test(req.url)) { res.writeHead(404).end(); return; }
  const up = http.request({ host: "127.0.0.1", port: 18080, path: req.url, method: req.method, headers: { ...req.headers, "cf-connecting-ip": "198.51.100.20" } },
    (r) => { res.writeHead(r.statusCode, r.headers); r.pipe(res); });
  up.on("error", () => { if (!res.headersSent) res.writeHead(502); res.end(); }); req.pipe(up);
}).listen(18445, "127.0.0.1");
JS
node "$work/tunnel.mjs" & echo $! > "$work/tunnel.pid"

cat > "$work/monitor.json" <<CONF
{"management":"http://127.0.0.1:18081","identity":"https://id.example.test:18443/realms/crm/.well-known/openid-configuration","ca":"$work/cert.pem",
 "resolve":{"id.example.test":"127.0.0.1","crm.example.test":"127.0.0.1"},"certificates":["crm.example.test:18445","id.example.test:18443"],"disks":["$work"],"limits":{"disk":0.02},
 "backup_marker":"$BACKUP_MARKER","state":"$work/state.json","alert":["node","-e","require('fs').appendFileSync(process.env.WORK+'/alerts',process.argv[1]+'\\\\n')"],
 "owners":{"readiness":"r","metrics":"r","errors":"r","latency":"r","database_pool":"r","queue_age":"r","failed_jobs":"r","backup":"r","disk":"r","certificate":"r","identity":"r"}}
CONF
date +%s > "$BACKUP_MARKER"
monitor() { python3 -I scripts/monitor.py "$work/monitor.json" | tail -1 | tr -d '\r'; }
[[ $(monitor) == 'MONITOR healthy' ]] || die "monitor: $(cat "$work/alerts" 2>/dev/null)"
ok 'the monitor reads the real metrics, certificates and identity provider'

base32() { python3 -c 'import base64,sys; print(base64.b32encode(sys.argv[1].encode()).decode())' "$1" | tr -d '\r'; }
# Playwright's request client resolves names in Node, not in Chromium.
cat > "$work/names.cjs" <<'JS'
const dns = require("node:dns");
const local = (host) => /\.example\.test$/.test(host) ? "127.0.0.1" : host;
const { lookup } = dns, promised = dns.promises.lookup;
dns.lookup = (host, ...rest) => lookup(local(host), ...rest);
dns.promises.lookup = (host, ...rest) => promised(local(host), ...rest);
JS
export NODE_OPTIONS="--require=$work/names.cjs"
export STAGING_URL=https://crm.example.test:18445 STAGING_ISSUER=https://id.example.test:18443/realms/crm STAGING_REHEARSAL=yes DRILL=$work/drill
export OWNER_EMAIL=owner@smoke.example.test OWNER_PASSWORD=$SMOKE_PASSWORD MEMBER_EMAIL=member@smoke.example.test MEMBER_PASSWORD=$SMOKE_PASSWORD
export OWNER_TOTP MEMBER_TOTP; OWNER_TOTP=$(base32 synthetic-owner-key-1) MEMBER_TOTP=$(base32 synthetic-member-key-1)
node scripts/staging-smoke.mjs || die 'smoke test'
cat > "$work/fresh.mjs" <<'JS'
import { createRequire } from "node:module"; const { chromium } = createRequire(process.cwd() + "/apps/web/package.json")("playwright");
const browser = await chromium.launch({ args: ["--host-resolver-rules=MAP *.test 127.0.0.1"] }); const page = await browser.newPage({ ignoreHTTPSErrors: true });
await page.goto(process.env.STAGING_URL); await page.getByRole("link", { name: "Sign in" }).click();
await page.locator('input[name="username"]').fill("fresh@smoke.example.test"); await page.locator('input[name="password"]').fill(process.env.SMOKE_PASSWORD);
await page.locator('input[name="password"]').press("Enter"); await page.locator('input[name="totp"]').waitFor({ timeout: 15000 });
if (!page.url().startsWith(process.env.STAGING_ISSUER)) process.exit(1);
if ((await page.request.get(process.env.STAGING_URL + "/v1/session")).status() !== 401) process.exit(1); await browser.close();
JS
node "$work/fresh.mjs" || die 'an account without a one-time code got in'
ok 'an account without a one-time code must set one up before it can enter'

before=$(sha256sum "$ATHENZ_SETTINGS/runtime.env")
bash scripts/rotate-secret.sh database || die 'database rotation'
bash scripts/rotate-secret.sh identity || die 'identity rotation'
[[ $(sha256sum "$ATHENZ_SETTINGS/runtime.env") != "$before" && $(wc -l < "$ATHENZ_SETTINGS/runtime.env") == 8 ]] || die 'rotation did not update the settings'
if PGPASSWORD=$DB_PASSWORD psql -XAtq -U crm_app -d crm -c 'select 1' >/dev/null 2>&1; then die 'the old database password still works'; fi
if grep -qF "$(sed -n 's/^DB_PASSWORD=//p' "$ATHENZ_SETTINGS/runtime.env")" "$work/pg.log"; then die 'the database log contains the new password'; fi
sleep 31 # A one-time code works once.
DRILL='' node scripts/staging-smoke.mjs > "$work/second" || { cat "$work/second"; die 'smoke test after rotation'; }
ok 'both secrets rotate, the old password stops working and sign-in still passes'
drill database-down; monitor >/dev/null || true
grep -q 'FIRING readiness' "$work/alerts" || die 'the outage did not raise an alert'
drill database-up; monitor >/dev/null
grep -q 'RESOLVED readiness' "$work/alerts" || die 'the alert did not resolve'
ok 'a database outage raises an alert that resolves after recovery'
drill identity-down; drill crm-restart; sleep 12
if curl -fs --max-time 2 http://127.0.0.1:18081/actuator/health/readiness >/dev/null; then die 'expected the CRM to need Keycloak at startup'; fi
drill identity-up; drill restart || die 'the CRM did not start after Keycloak returned'
ok 'KNOWN LIMIT: the CRM cannot start while Keycloak is down. It starts once Keycloak is back'
if grep -qiE 'smoke\.example\.test|Smoke check|JSESSIONID|code=' "$work/crm.log"; then die 'the application log contains personal data or a session value'; fi
ok "the application log has no addresses, names or tokens ($(wc -l < "$work/crm.log") lines)"
echo STAGING_REHEARSAL_PASSED
