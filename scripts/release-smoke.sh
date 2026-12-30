#!/usr/bin/env bash
# Run only on a development host after make release. No deployment credentials.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
(cd apps/api/target && sha256sum -c SHA256SUMS)
jar=(apps/api/target/crm-*.jar)
temp=$(mktemp -d "$TMPDIR/release.XXXXXXXX")
db=crm-release-${temp##*.}
cleanup() {
  if [[ -n ${app:-} ]]; then kill "$app" 2>/dev/null || true; wait "$app" || true; fi
  if [[ -n ${issuer:-} ]]; then kill "$issuer" 2>/dev/null || true; wait "$issuer" || true; fi
  if [[ -n ${container:-} ]]; then
    docker exec "$container" sh -c 'kill -TERM 1' >/dev/null 2>&1 || true
    timeout 20 docker wait "$container" >/dev/null || true
    docker rm -v "$container" >/dev/null
  fi
  rm -rf "$temp"
}
trap cleanup EXIT
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=id.example.test \
  -addext 'subjectAltName=DNS:id.example.test,IP:127.0.0.1' \
  -keyout "$temp/key" -out "$temp/cert" 2>/dev/null
keytool -importcert -noprompt -keystore "$temp/trust" -storepass changeit -file "$temp/cert"
echo '127.0.0.1 id.example.test localhost' >"$temp/hosts"
runtime=$(openssl rand -hex 24)
migration=$(openssl rand -hex 24)
container=$(POSTGRES_PASSWORD=$(openssl rand -hex 24) docker create --name "$db" \
  -e POSTGRES_PASSWORD -e POSTGRES_DB=crm -p 127.0.0.1::5432 \
  --entrypoint sh postgres@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5 \
  -c 'chown postgres /tmp/key /tmp/cert && chmod 600 /tmp/key &&
      exec docker-entrypoint.sh postgres -c ssl=on -c ssl_cert_file=/tmp/cert -c ssl_key_file=/tmp/key')
docker cp "$temp/key" "$container:/tmp/key"
docker cp "$temp/cert" "$container:/tmp/cert"
docker start "$container" >/dev/null
for i in {1..60}; do
  if docker exec "$container" pg_isready -h 127.0.0.1 -U postgres -d crm >/dev/null; then break; fi
  sleep 0.5
done
docker exec -i -e DB_PASSWORD="$runtime" -e MIGRATION_PASSWORD="$migration" "$container" \
  psql -Xq -U postgres -d crm -v ON_ERROR_STOP=1 <infra/docker/roles.sql
port=$(docker port "$container" 5432/tcp | cut -d: -f2)
url="jdbc:postgresql://127.0.0.1:$port/crm?sslmode=verify-full&sslrootcert=$temp/cert"
env -i PATH="$PATH" DB_URL="$url" MIGRATION_PASSWORD="$migration" java -jar "${jar[0]}" --migrate
python3 - "$temp" <<'PY' &
import http.server, json, pathlib, ssl, sys
root = pathlib.Path(sys.argv[1])
class Discovery(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        data = dict(issuer=origin, authorization_endpoint=origin+'/authorize',
                    token_endpoint=origin+'/token', jwks_uri=origin+'/keys',
                    response_types_supported=['code'], subject_types_supported=['public'],
                    id_token_signing_alg_values_supported=['RS256'])
        self.send_response(200)
        self.send_header('Content-Type','application/json')
        self.end_headers()
        self.wfile.write(json.dumps(data).encode())
server = http.server.HTTPServer(('127.0.0.1',0),Discovery)
tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
tls.load_cert_chain(root/'cert',root/'key')
server.socket = tls.wrap_socket(server.socket,server_side=True)
origin = 'https://id.example.test:' + str(server.server_port)
(root/'origin').write_text(origin)
server.serve_forever()
PY
issuer=$!
for i in {1..30}; do [[ -s $temp/origin ]] && break; sleep 0.1; done
base=http://127.0.0.1:18081
management=http://127.0.0.1:18083/actuator
if curl -s --max-time 2 "$base" >/dev/null; then echo 'Port 18081 busy' >&2; exit 1; fi
start_app() {
env -i PATH="$PATH" DB_URL="$url" DB_PASSWORD="$runtime" SERVER_PORT=18081 CRM_MANAGEMENT_PORT=18083 \
  SPRING_PROFILES_ACTIVE=prod APP_ORIGIN=https://crm.example.test \
  OIDC_SECRET="$(openssl rand -hex 24)" OIDC_ISSUER="$(cat "$temp/origin")" \
  timeout 90 java -Djdk.net.hosts.file="$temp/hosts" -Djavax.net.ssl.trustStore="$temp/trust" \
  -Djavax.net.ssl.trustStorePassword=changeit -jar "${jar[0]}" >.local/prod-smoke.log 2>&1 &
app=$!
}
admin() { docker exec "$container" psql -Xq -U postgres -d crm -v ON_ERROR_STOP=1 -c "$1"; }
admin 'ALTER ROLE crm_app BYPASSRLS'
start_app
if wait "$app"; then echo 'Unsafe role accepted' >&2; exit 1; fi
unset app
grep -q 'Unsafe CRM database role' .local/prod-smoke.log
admin 'ALTER ROLE crm_app NOBYPASSRLS'
start_app
for i in {1..60}; do
  kill -0 "$app" || exit 1
  if curl -fs "$management/health/readiness" | grep -q '"UP"'; then break; fi
  sleep 1
done
curl -fsS "$management/health/readiness" | grep -q '"UP"'
# Metrics stay on the management port, and the public port exposes neither health details nor metrics.
curl -fsS "$management/prometheus" | grep '^crm_agent_jobs_waiting' >/dev/null
for path in health prometheus metrics env; do
  [[ $(curl -so /dev/null -w '%{http_code}' "$base/actuator/$path") =~ ^(401|403|404)$ ]]
done
curl -fsS "$base/" | grep -q '/assets/'
[[ $(curl -so /dev/null -w '%{http_code}' "$base/v1/session") == 401 ]]
curl -sS -D "$temp/headers" -o /dev/null "$base/oauth2/authorization/keycloak"
grep -Ei '^set-cookie: .*; Secure; HttpOnly; SameSite=Lax' "$temp/headers" >/dev/null
grep -i '^strict-transport-security: max-age=31536000' "$temp/headers" >/dev/null
grep -Ei '^location: https://id.example.test:.*redirect_uri=https(%3A|:)(%2F%2F|//)crm.example.test' "$temp/headers" >/dev/null
echo 'Production profile, TLS migration, readiness, cookie and redirect checks passed'
