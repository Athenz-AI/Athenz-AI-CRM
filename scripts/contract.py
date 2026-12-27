"""Emit the reviewed M0 wire contract and compare paths/records to Spring sources."""
import json
import re
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1]
java = root / 'apps/api/src/main/java/ai/athenz/crm/tenancy'
controller = (java / 'WorkspaceController.java').read_text()
service = (java / 'WorkspaceService.java').read_text()
output = root / 'packages/api-contract/openapi.json'
text = {'type': 'string'}
uuid = dict(text, format='uuid')
email = dict(text, format='email', maxLength=254)
name = dict(text, minLength=1, maxLength=80)
roles = ['OWNER', 'ADMIN', 'MANAGER', 'REP', 'DELIVERY', 'READ_ONLY']
role = dict(text, enum=roles)


def ref(model):
    return {'$ref': '#/components/schemas/' + model}


def collection(model):
    return {'type': 'array', 'maxItems': 100, 'items': ref(model)}


def record(**fields):
    obj = {'type': 'object', 'properties': fields, 'additionalProperties': False}
    if fields:
        obj['required'] = list(fields)
    return obj


schemas = {
    'Session': record(email=email, csrf=text, workspaces=collection('Workspace')),
    'Workspace': record(id=uuid, name=name, role=role),
    'Member': record(id=uuid, email=email, role=role, status=dict(text, enum=['ACTIVE', 'INVITED', 'EXPIRED'])),
    'Create': record(name=name),
    'Created': record(id=uuid),
    'Invite': record(email=email, role=dict(text, enum=roles[1:])),
    'Accept': record(),
    'Error': record(code=text, message=text, request_id=uuid)
}
routes = [
    ('GET', '/session', 'session', None, ref('Session')),
    ('POST', '/workspaces', 'create', 'Create', ref('Created')),
    ('GET', '/workspaces/{id}/members', 'members', None, collection('Member')),
    ('POST', '/workspaces/{id}/members', 'invite', 'Invite', ref('Created')),
    ('POST', '/workspaces/{id}/accept', 'accept', 'Accept', ref('Created')),
    ('DELETE', '/workspaces/{id}/members/{member}', 'revoke', None, None)
]
paths = {}


def json_body(schema):
    return {'content': {'application/json': {'schema': schema}}}


def parameter(field, location, schema):
    return {'name': field, 'in': location, 'required': location != 'query', 'schema': schema}


for verb, path, action, body, response in routes:
    args = [parameter(p, 'path', uuid) for p in re.findall(r'{(\w+)}', path)]
    if action in {'members', 'session'}:
        args.append(parameter('after', 'query', uuid))
    if action == 'session':
        args.append(parameter('focus', 'query', uuid))
    if action == 'members':
        args.append(parameter('q', 'query', dict(text, maxLength=254)))
    if verb != 'GET':
        args.append(parameter('X-CSRF-TOKEN', 'header', text))
    op = {'operationId': action, 'parameters': args}
    if body:
        args.append(parameter('Idempotency-Key', 'header', uuid))
        op['requestBody'] = dict(json_body(ref(body)), required=True)
    success = {'200': dict(json_body(response), description='Success')} if response else {'204': {'description': 'Revoked'}}
    op['responses'] = dict(success, default=dict(json_body(ref('Error')), description='Request denied or failed'))
    paths.setdefault('/v1'+path, {})[verb.lower()] = op

spec = {'openapi': '3.1.0', 'info': {'title': 'Athenz workspace API', 'version': '1.0.0'},
        'paths': paths, 'security': [{'session': []}],
        'components': {'securitySchemes': {'session': {'type': 'apiKey', 'name': 'JSESSIONID', 'in': 'cookie'}},
                       'schemas': schemas}}
actual = {(v.upper(), p) for v, p in re.findall(r'@(\w+)Mapping\("([^"]+)"\)', controller) if v != 'Request'}
if actual != {(v, p) for v, p, *_ in routes} or '@RequestMapping("/v1")' not in controller:
    sys.exit('Spring route drift')
for model, schema in schemas.items():
    if model == 'Error':
        continue
    signature = re.search(r'record '+model+r'\((.*?)\) \{', controller+service).group(1)
    fields = [part.split()[-1] for part in signature.split(',')] if signature else []
    if fields != list(schema['properties']):
        sys.exit('Wire record drift: '+model)
content = json.dumps(spec, indent=2)+'\n'
if '--check' in sys.argv:
    if output.read_text() != content:
        sys.exit('Regenerate with python3 scripts/contract.py and review the API changes')
else:
    output.write_text(content)
