#!/usr/bin/env bash
# Exercise the real Spring and Keycloak redirects without following them to Google.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/tooling-env.sh
source scripts/local-env.sh
temp=$(mktemp -d "$TMPDIR/google.XXXXXXXX")
cleanup() {
  if [[ -n ${app:-} ]]; then kill "$app" 2>/dev/null || true; wait "$app" || true; fi
  if [[ -n ${broker:-} ]]; then
    docker exec "$broker" bash -c 'kill -TERM 1' >/dev/null 2>&1 || true
    timeout 30 docker wait "$broker" >/dev/null || true
    docker rm -v "$broker" >/dev/null
  fi
  rm -rf "$temp"
}
trap cleanup EXIT
python3 - "$temp/realm.json" <<'PY'
import json,sys
with open('infra/docker/crm-realm.json') as f: realm=json.load(f)
realm['users']=[]
with open('infra/identity/google.json') as f: provider=json.load(f)
assert provider['trustEmail'] is True and provider['config']['syncMode']=='FORCE'
assert provider['config']['filteredByClaim']=='true'
assert provider['config']['claimFilterName']=='email_verified'
assert provider['config']['claimFilterValue']=='^true$'
realm['identityProviders']=[provider]
with open(sys.argv[1],'w') as f: json.dump(realm,f)
PY
# Do not pass the development realm secret into the disposable realm.
chmod 644 "$temp/realm.json"
OIDC_SECRET=$(openssl rand -hex 24)
export OIDC_SECRET
broker=$(docker create -v "$temp/realm.json:/opt/keycloak/data/import/crm-realm.json:ro" -p 127.0.0.1::8080 -e OIDC_SECRET \
  -e GOOGLE_CLIENT_ID=synthetic.apps.googleusercontent.com -e GOOGLE_CLIENT_SECRET=synthetic-only \
  "$(docker compose images -q identity | head -1)" start-dev --import-realm)
docker start "$broker" >/dev/null
export OIDC_ISSUER="http://localhost:$(docker port "$broker" 8080/tcp | cut -d: -f2)/realms/crm"
for i in {1..70}; do
  if curl -fs --max-time 2 "$OIDC_ISSUER/.well-known/openid-configuration" >/dev/null; then break; fi
  sleep 1
done
curl -fsS "$OIDC_ISSUER/.well-known/openid-configuration" >/dev/null
export SERVER_PORT=18082 CRM_GOOGLE_LOGIN=true
base=http://127.0.0.1:$SERVER_PORT
if curl -s --max-time 2 "$base" >/dev/null; then echo 'Port 18082 in use' >&2; exit 1; fi
unset DEMO_PASSWORD MIGRATION_PASSWORD
SPRING_FLYWAY_ENABLED=false java -jar apps/api/target/crm-*.jar >.local/google-smoke.log 2>&1 &
app=$!
for i in {1..45}; do
  kill -0 "$app" || exit 1
  if curl -fs --max-time 2 "$base/actuator/health/readiness" | grep -q '"UP"'; then break; fi
  sleep 1
done
unset DB_PASSWORD OIDC_SECRET
cd apps/web
node --input-type=module - "$base" <<'JS'
import { chromium } from 'playwright';
import assert from 'node:assert/strict';
const browser = await chromium.launch();
try {
  const page = await browser.newPage({baseURL:process.argv[2]});
  const issuer = process.env.OIDC_ISSUER;
  const session = await page.request.get('/v1/session');
  assert.equal(session.status(),401);
  assert.equal(session.headers()['x-crm-google-login'],'enabled');
  for (const suffix of ['', '?provider=unknown&kc_idp_hint=google']) {
    const response = await page.request.get('/oauth2/authorization/keycloak'+suffix,{maxRedirects:0});
    assert.equal(response.status(),302);
    const url = new URL(response.headers().location);
    assert.equal(url.searchParams.has('kc_idp_hint'),false);
  }
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if ([process.argv[2],new URL(issuer).origin].includes(url.origin)) return route.continue();
    return route.abort();
  });
  const observed = [];
  page.on('request', req => {
    if(req.isNavigationRequest()) observed.push(new URL(req.url()));
  });
  await page.goto('/');
  const link = page.getByRole('link',{name:'Continue with Google'});
  await link.waitFor({timeout:7000});
  await page.evaluate(()=>document.fonts.ready);
  await page.screenshot({path:'../../.local/google-preview.png'});
  await Promise.all([
    page.waitForRequest(r=>new URL(r.url()).hostname==='accounts.google.com',{timeout:7000}),
    link.click({timeout:5000,noWaitAfter:true})
  ]);
  const auth = observed.find(u=>u.href.startsWith(issuer+'/protocol/openid-connect/auth?'));
  assert(auth);
  assert.equal(auth.searchParams.get('kc_idp_hint'),'google');
  assert.equal(auth.searchParams.get('max_age'),'0');
  assert.equal(auth.searchParams.get('code_challenge_method'),'S256');
  assert(auth.searchParams.get('state') && auth.searchParams.get('nonce'));
  const google = observed.at(-1);
  assert.equal(google.origin,'https://accounts.google.com');
  assert.equal(google.searchParams.get('client_id'),'synthetic.apps.googleusercontent.com');
  assert.equal(google.searchParams.get('redirect_uri'),issuer+'/broker/google/endpoint');
  assert.equal(google.searchParams.get('response_type'),'code');
  assert(google.searchParams.get('state'));
  console.log('Verified CRM to Keycloak to Google redirect, intercepted before external access.');
} finally { await browser.close(); }
JS
