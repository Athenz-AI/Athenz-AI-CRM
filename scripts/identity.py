#!/usr/bin/env python3
"""Apply or check the production Keycloak realm. Standard library only.

  identity.py apply CONFIG       create the realm or bring it back to the reviewed settings
  identity.py check CONFIG       report every difference and exit 1 if there is one
  identity.py set-secret CONFIG  set the CRM client secret from CRM_OIDC_SECRET

KC_ADMIN_CLIENT and KC_ADMIN_SECRET come from the environment. Use a temporary service account and delete it afterwards.
"""
import json, os, re, socket, ssl, sys, urllib.error, urllib.parse, urllib.request
from pathlib import Path

FLOW, BROKER = 'crm browser', 'crm broker mfa'
REALM = {
    'enabled': True, 'sslRequired': 'external', 'registrationAllowed': False, 'verifyEmail': True, 'loginWithEmailAllowed': True,
    'duplicateEmailsAllowed': False, 'editUsernameAllowed': False, 'resetPasswordAllowed': True, 'rememberMe': False,
    'bruteForceProtected': True, 'permanentLockout': False, 'failureFactor': 5, 'waitIncrementSeconds': 60,
    'maxFailureWaitSeconds': 900, 'maxDeltaTimeSeconds': 43200,
    'passwordPolicy': 'length(14) and notUsername and notEmail and passwordHistory(5)',
    'accessTokenLifespan': 300, 'ssoSessionIdleTimeout': 900, 'ssoSessionMaxLifespan': 28800,
    # Send the whole policy. Keycloak stores a partial one and then fails every read of the realm.
    'otpPolicyType': 'totp', 'otpPolicyAlgorithm': 'HmacSHA1', 'otpPolicyInitialCounter': 0, 'otpPolicyLookAheadWindow': 1, 'otpPolicyDigits': 6, 'otpPolicyPeriod': 30, 'otpPolicyCodeReusable': False,
    'eventsEnabled': True, 'eventsExpiration': 7776000, 'adminEventsEnabled': True, 'adminEventsDetailsEnabled': False,
    'browserFlow': FLOW,
}
CLIENT = {
    'clientId': 'crm', 'protocol': 'openid-connect', 'enabled': True, 'publicClient': False, 'standardFlowEnabled': True,
    'implicitFlowEnabled': False, 'directAccessGrantsEnabled': False, 'serviceAccountsEnabled': False, 'webOrigins': [],
}


def resolve(names):
    """Optional fixed addresses, for hosts whose public name does not resolve locally."""
    original = socket.getaddrinfo
    socket.getaddrinfo = lambda host, *args, **kw: original(names.get(host, host), *args, **kw)


class Keycloak:
    def __init__(self, config):
        self.base, self.realm = config['url'].rstrip('/'), config['realm']
        if not re.fullmatch(r'https://[a-z0-9.-]+(:\d+)?', self.base):
            sys.exit('The Keycloak URL must use HTTPS')
        self.context = ssl.create_default_context(cafile=config.get('ca'))
        form = urllib.parse.urlencode(dict(grant_type='client_credentials', client_id=os.environ['KC_ADMIN_CLIENT'],
                                           client_secret=os.environ['KC_ADMIN_SECRET'])).encode()
        self.token = None
        self.token = self.call('POST', '/realms/master/protocol/openid-connect/token', form)['access_token']

    def call(self, method, path, body=None, missing=False):
        headers = {'Authorization': 'Bearer ' + self.token} if self.token else {}
        if body is not None and not isinstance(body, bytes):
            body, headers['Content-Type'] = json.dumps(body).encode(), 'application/json'
        request = urllib.request.Request(self.base + path, body, headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=30, context=self.context) as response:
                content = response.read()
                return json.loads(content) if content else None
        except urllib.error.HTTPError as error:
            if error.code == 404 and missing:
                return None
            sys.exit(f'Keycloak refused {method} {path.split("?")[0]} with {error.code}')  # Never print the body.

    def admin(self, method, path='', body=None, missing=False):
        return self.call(method, f'/admin/realms/{self.realm}{path}', body, missing)

    def client(self, name):
        found = self.admin('GET', '/clients?clientId=' + name)
        return found[0] if found else None

    def executions(self, flow):
        return self.admin('GET', f'/authentication/flows/{urllib.parse.quote(flow)}/executions', missing=True)


def wanted(config):
    origin = config['crm_origin']
    if not re.fullmatch(r'https://[a-z0-9.-]+(:\d+)?', origin):
        sys.exit('The CRM origin must be an exact HTTPS origin')
    realm = dict(REALM, realm=config['realm'], displayName='ATHENZ CRM')
    if config.get('theme'):
        realm['loginTheme'] = config['theme']
    client = dict(CLIENT, redirectUris=[origin + '/login/oauth2/code/keycloak'])
    return realm, client


def is_condition(step):
    return step.get('providerId', '').startswith('conditional-')


def step_requirement(step):
    """One-time codes are mandatory. Keycloak asks anyone without one to set it up before the login finishes."""
    if step.get('authenticationFlow') and '2FA' in step['displayName']:
        return 'REQUIRED'
    if step.get('providerId') == 'auth-otp-form':
        return 'REQUIRED'
    if is_condition(step) or step.get('providerId') in ('webauthn-authenticator', 'auth-recovery-authn-code-form'):
        return 'DISABLED'
    return None


def second_factor(steps):
    """Only the steps inside the copied two-factor subflow. The organization subflow also contains conditions."""
    inside, level = [], None
    for step in steps or []:
        if level is not None and step['level'] <= level:
            level = None
        if step.get('authenticationFlow') and '2FA' in step['displayName']:
            level = step['level']
            inside.append(step)
        elif level is not None:
            inside.append(step)
    return inside


def apply(keycloak, config):
    realm, client = wanted(config)
    if not keycloak.admin('GET', missing=True):
        keycloak.call('POST', '/admin/realms', {'realm': config['realm'], 'enabled': True, 'registrationAllowed': False})
        print('Created the realm')
    if keycloak.executions(FLOW) is None:
        keycloak.admin('POST', '/authentication/flows/browser/copy', {'newName': FLOW})
    for step in second_factor(keycloak.executions(FLOW)):
        requirement = step_requirement(step)
        if requirement and step['requirement'] != requirement:
            keycloak.admin('PUT', f'/authentication/flows/{urllib.parse.quote(FLOW)}/executions', dict(step, requirement=requirement))
    if keycloak.executions(BROKER) is None:
        keycloak.admin('POST', '/authentication/flows', {'alias': BROKER, 'providerId': 'basic-flow', 'topLevel': True, 'builtIn': False})
        keycloak.admin('POST', f'/authentication/flows/{urllib.parse.quote(BROKER)}/executions/execution', {'provider': 'auth-otp-form'})
        for step in keycloak.executions(BROKER):
            keycloak.admin('PUT', f'/authentication/flows/{urllib.parse.quote(BROKER)}/executions', dict(step, requirement='REQUIRED'))
    if os.environ.get('SMTP_PASSWORD') is not None and config.get('smtp'):
        realm['smtpServer'] = dict(config['smtp'], password=os.environ['SMTP_PASSWORD'])
    keycloak.admin('PUT', '', realm)
    existing = keycloak.client('crm')
    if existing:
        keycloak.admin('PUT', '/clients/' + existing['id'], dict(existing, **client))
    else:
        if len(os.environ.get('CRM_OIDC_SECRET', '')) < 32:
            sys.exit('Set CRM_OIDC_SECRET to at least 32 random characters for the first run')
        keycloak.admin('POST', '/clients', dict(client, secret=os.environ['CRM_OIDC_SECRET']))
    command = keycloak.client('admin-cli')
    if command and (command['enabled'] or command['directAccessGrantsEnabled']):
        keycloak.admin('PUT', '/clients/' + command['id'], dict(command, enabled=False, directAccessGrantsEnabled=False))
    for provider in keycloak.admin('GET', '/identity-provider/instances'):
        if provider.get('postBrokerLoginFlowAlias') != BROKER:
            keycloak.admin('PUT', '/identity-provider/instances/' + provider['alias'], dict(provider, postBrokerLoginFlowAlias=BROKER))


def check(keycloak, config):
    realm, client = wanted(config)
    problems = []
    actual = keycloak.admin('GET', missing=True)
    if not actual:
        return ['the realm does not exist']
    problems += [f'realm setting {key}' for key, value in realm.items() if actual.get(key) != value]
    if not actual.get('smtpServer', {}).get('host'):
        problems.append('no mail server, so email addresses cannot be verified')
    found = keycloak.client('crm')
    if not found:
        problems.append('the crm client does not exist')
    else:
        problems += [f'client setting {key}' for key, value in client.items() if found.get(key) != value]
    command = keycloak.client('admin-cli')
    if command and command['enabled']:
        problems.append('admin-cli is enabled')
    steps = second_factor(keycloak.executions(FLOW))
    if not any(step.get('providerId') == 'auth-otp-form' for step in steps):
        problems.append('the login flow has no one-time code step')
    problems += [f'login step {step["displayName"]}' for step in steps if step_requirement(step) not in (None, step['requirement'])]
    if [step['requirement'] for step in keycloak.executions(BROKER) or []] != ['REQUIRED']:
        problems.append('brokered sign-in does not require a one-time code')
    for provider in keycloak.admin('GET', '/identity-provider/instances'):
        if provider['enabled'] and provider.get('postBrokerLoginFlowAlias') != BROKER:
            problems.append(f'provider {provider["alias"]} skips the one-time code')
        if provider['alias'] == 'google' and provider['config'].get('claimFilterValue') != '^true$':
            problems.append('Google accepts unverified email addresses')
    first = 0
    while users := keycloak.admin('GET', f'/users?first={first}&max=100&briefRepresentation=true'):
        first += len(users)
        demo = sum(1 for user in users if re.search(r'@(.+\.)?(test|example|invalid|localhost)$|@example\.(com|org|net)$', user.get('email', '')))
        if demo and not config.get('allow_test_users'):
            problems.append(f'{demo} demo or test users')
    return problems


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in ('apply', 'check', 'set-secret'):
        sys.exit(__doc__)
    config = json.loads(Path(sys.argv[2]).read_text())
    resolve(config.get('resolve', {}))
    keycloak = Keycloak(config)
    if sys.argv[1] == 'set-secret':
        if len(os.environ.get('CRM_OIDC_SECRET', '')) < 32:
            sys.exit('CRM_OIDC_SECRET needs at least 32 characters')
        found = keycloak.client('crm')
        keycloak.admin('PUT', '/clients/' + found['id'], dict(found, secret=os.environ['CRM_OIDC_SECRET']))
        print('Client secret replaced')
        return
    if sys.argv[1] == 'apply':
        apply(keycloak, config)
    problems = check(keycloak, config)
    for problem in problems:
        print('DIFFERS: ' + problem)
    if problems:
        sys.exit(1)
    print('IDENTITY_OK')


if __name__ == '__main__':
    main()
