"""Emit the reviewed CRM wire contract and compare paths/records to Spring sources."""
import json
import re
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1]
java = root / 'apps/api/src/main/java/ai/athenz/crm/tenancy'
controller = (java / 'WorkspaceController.java').read_text()
lead = java.parent / 'leads'
controller += (lead / 'LeadController.java').read_text()
service = (java / 'WorkspaceService.java').read_text()
service += (lead / 'LeadService.java').read_text() + (lead / 'LeadDraft.java').read_text()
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
    'Error': record(code=text, message=text, request_id=uuid),
    'LeadError': record(code=text, message=text, request_id=uuid, field=text),
    'LeadCreated': record(id=uuid)
}
lead_fields = {
    'name': dict(text, minLength=1, maxLength=120),
    'company': dict(text, maxLength=160),
    'email': dict(text, maxLength=254),
    'phone': dict(text, maxLength=40),
    'domain': dict(text, maxLength=254),
    'source': dict(text, enum=['REFERRAL','WEBSITE','EVENT','OUTBOUND','OTHER']),
    'channel': dict(text, enum=['EMAIL','PHONE','WEB','IN_PERSON','OTHER']),
    'provenance': dict(text, minLength=1, maxLength=500),
    'permissionBasis': dict(text, enum=['UNKNOWN','CONSENT_RECORDED','OTHER_BASIS_RECORDED','DO_NOT_CONTACT']),
}
schemas['LeadDraft'] = record(**lead_fields)
schemas['LeadDraft']['required'] = ['name','source','channel','provenance','permissionBasis']
schemas['LeadView'] = record(id=uuid, **lead_fields, verification=dict(text, enum=['UNVERIFIED']),
                             createdAt=dict(text, format='date-time'), merged={'type':'boolean'}, possibleDuplicate={'type':'boolean'})
schemas['DuplicateCandidate'] = record(
    id=uuid,name=text,company=text,
    reason=dict(text, enum=['SAME_EMAIL','SAME_PHONE','SAME_DOMAIN','SAME_COMPANY','SIMILAR_COMPANY'])
)
schemas['MergeLead'] = record(survivorId=uuid,confirmation=dict(text, enum=['MERGE']))
schemas['LeadMerged'] = record(sourceId=uuid,survivorId=uuid)
routes = [
    ('GET', '/session', 'session', None, ref('Session')),
    ('POST', '/workspaces', 'create', 'Create', ref('Created')),
    ('GET', '/workspaces/{id}/members', 'members', None, collection('Member')),
    ('POST', '/workspaces/{id}/members', 'invite', 'Invite', ref('Created')),
    ('POST', '/workspaces/{id}/accept', 'accept', 'Accept', ref('Created')),
    ('POST', '/workspaces/{id}/leads', 'createLead', 'LeadDraft', ref('LeadCreated')),
    ('GET', '/workspaces/{id}/leads', 'listLeads', None, dict(collection('LeadView'), maxItems=25)),
    ('GET', '/workspaces/{id}/leads/{lead}', 'getLead', None, ref('LeadView')),
    ('GET', '/workspaces/{id}/leads/{lead}/candidates', 'leadCandidates', None,
     dict(collection('DuplicateCandidate'), maxItems=10)),
    ('POST', '/workspaces/{id}/leads/{lead}/merge', 'mergeLead', 'MergeLead', ref('LeadMerged')),
    ('DELETE', '/workspaces/{id}/members/{member}', 'revoke', None, None)
]
paths = {}


def json_body(schema):
    return {'content': {'application/json': {'schema': schema}}}


def parameter(field, location, schema):
    return {'name': field, 'in': location, 'required': location != 'query', 'schema': schema}


for verb, path, action, body, response in routes:
    args = [parameter(p, 'path', uuid) for p in re.findall(r'{(\w+)}', path)]
    if action in {'members', 'session', 'listLeads'}:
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
    if action == 'createLead':
        op['responses']['201'] = op['responses'].pop('200')
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('LeadError')]}),
                                     description='Invalid input')
    if action == 'mergeLead':
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('LeadError')]}),
                                     description='Invalid selection or missing explicit confirmation')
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
    signature = re.search(r'record '+model+r'\((.*?)\) \{', controller+service, re.S).group(1)
    fields = [part.split()[-1] for part in signature.split(',')] if signature else []
    if fields != list(schema['properties']):
        sys.exit('Wire record drift: '+model)
content = json.dumps(spec, indent=2)+'\n'
if '--check' in sys.argv:
    if output.read_text() != content:
        sys.exit('Regenerate with python3 scripts/contract.py and review the API changes')
else:
    output.write_text(content)
