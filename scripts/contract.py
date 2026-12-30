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
customer = java.parent / 'customers'
controller += (customer / 'CustomerController.java').read_text()
controller += (customer / 'ConversionController.java').read_text()
access = java.parent / 'access'
controller += (access / 'AccessController.java').read_text()
custom = java.parent / 'fields'
controller += (custom / 'FieldController.java').read_text()
pipeline = java.parent / 'pipeline'
controller += (pipeline / 'PipelineController.java').read_text()
deals = java.parent / 'deals'
controller += (deals / 'DealController.java').read_text()
service = (java / 'WorkspaceService.java').read_text() + (java / 'Features.java').read_text()
service += (lead / 'LeadService.java').read_text() + (lead / 'LeadDraft.java').read_text()
service += (customer / 'CustomerData.java').read_text()
service += (customer / 'ConversionService.java').read_text()
service += (access / 'AccessService.java').read_text()
service += (custom / 'FieldService.java').read_text()
service += (pipeline / 'PipelineService.java').read_text()
service += (deals / 'DealService.java').read_text()
controller += (java.parent/'agents/AgentController.java').read_text()
service += (java.parent/'agents/AgentService.java').read_text()
controller += (java.parent/'agents/GmailController.java').read_text()
service += (java.parent/'agents/GmailService.java').read_text()
service += (java.parent/'agents/LiveConversation.java').read_text()
outreach = java.parent / 'outreach'
controller += (outreach / 'OutreachController.java').read_text()
service += (outreach / 'OutreachService.java').read_text()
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
    'Session': record(email=email, csrf=text, workspaces=collection('Workspace'), features={'$ref':'#/components/schemas/Features'}, canCreateWorkspaces={'type':'boolean'}),
    'Features': record(ai={'type':'boolean'}, voice={'type':'boolean'}, gmail={'type':'boolean'}),
    'Workspace': record(id=uuid, name=name, role=role, timeZone=text, version={'type':'integer','minimum':1}),
    'WorkspaceSettings': record(version={'type':'integer','minimum':1}, timeZone=dict(text, description='IANA time zone, such as Asia/Kolkata')),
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
version = {'type': 'integer', 'minimum': 1}
nullable_uuid = {'anyOf': [uuid, {'type': 'null'}]}
nullable_timestamp = {'anyOf': [dict(text, format='date-time'), {'type': 'null'}]}
member_ids = {'type':'array', 'items':uuid, 'maxItems':100, 'uniqueItems':True}
schemas['TeamDraft'] = record(name=name, memberIds=member_ids)
schemas['TeamEdit'] = record(name=name, memberIds=member_ids, version=version)
schemas['TeamView'] = record(id=uuid, name=name, version=version, memberIds=member_ids)
schemas['RecordAccess'] = record(ownerId=nullable_uuid, version=version, memberIds=member_ids)
stage_fields = dict(name=name, probability={'type':'integer','minimum':0,'maximum':100},
                    outcome=dict(text, enum=['OPEN','WON','LOST']))
schemas['StageDraft'] = record(id=uuid, **stage_fields)
schemas['StageDraft']['required'] = list(stage_fields)
schemas['StageView'] = record(id=uuid, **stage_fields)
stage_drafts = dict(collection('StageDraft'), minItems=3, maxItems=30,
                    description='One or more OPEN stages, then WON at 100 and LOST at 0. Retain all prior IDs and outcomes on edit. Omit IDs for new stages.')
schemas['PipelineDraft'] = record(name=name, stages=stage_drafts)
schemas['PipelineEdit'] = record(name=name, stages=stage_drafts, version=version)
schemas['PipelineView'] = record(id=uuid, name=name, version=version,
                                 stages=dict(collection('StageView'), minItems=3, maxItems=30))
definition = dict(name=name, type=dict(text, enum=['TEXT','NUMBER','DATE','BOOLEAN','CHOICE']),
                  required={'type':'boolean'}, options={'type':'array','maxItems':30,'uniqueItems':True,'items':name})
schemas['FieldDraft'] = record(**definition)
schemas['FieldEdit'] = record(**definition, version=version)
schemas['FieldView'] = record(id=uuid, **definition, version=version)
schemas['FieldValue'] = record(fieldId=uuid, version=version, value=dict(text,minLength=1,maxLength=500))
custom_values = dict(collection('FieldValue'),maxItems=20)
deal_title = dict(text, minLength=1, maxLength=160)
closing = dict(amount={'type':['string','null'], 'pattern':r'^(0|[1-9][0-9]{0,14})([.][0-9]{1,4})?$'},
               currency={'type':['string','null'],'pattern':'^[A-Z]{3}$'},
               closeDate={'type':['string','null'],'format':'date'},
               lostReason={'type':['string','null'],'minLength':1,'maxLength':500})
schemas['DealDraft'] = record(title=deal_title, accountId=uuid, contactId=uuid, pipelineId=uuid,
                              customFields=custom_values, unassigned={'type':'boolean'})
schemas['DealDraft']['required'] = ['title','accountId','contactId','pipelineId']
schemas['DealDraft']['description'] = 'Use an active account and its active contact. Only administrators and owners may create unassigned deals.'
schemas['DealEdit'] = record(version=version, title=deal_title, customFields=custom_values)
schemas['DealEdit']['required'] = ['version','title']
schemas['DealArchive'] = record(version=version)
schemas['DealMove'] = record(version=version, stageId=uuid, **closing)
schemas['DealMove']['required'] = ['version','stageId']
schemas['DealMove']['description'] = (
    'Move to a different stage on the current pipeline. WON requires a positive decimal string, ISO 4217 currency and date. '
    'LOST requires a reason. Omit unrelated closing fields. Reopening clears closing data and preserves history.')
schemas['DealView'] = record(id=uuid, title=deal_title, accountId=nullable_uuid, contactId=nullable_uuid,
                             ownerId=nullable_uuid, pipelineId=uuid, stageId=uuid, stageName=name,
                             outcome=stage_fields['outcome'], **closing, createdAt=dict(text,format='date-time'),
                             archivedAt=nullable_timestamp, version=version)
schemas['DealHistory'] = record(version=version, fromStageId=nullable_uuid,
                                fromStageName={'anyOf':[name,{'type':'null'}]}, toStageId=uuid, toStageName=name,
                                outcome=stage_fields['outcome'], **closing, createdAt=dict(text,format='date-time'))
schemas['Qualification'] = record(version=version)
schemas['ConversionDraft'] = record(version=version, pipelineId=uuid, dealTitle=dict(text,minLength=1,maxLength=160),
                                    accountId=nullable_uuid, contactId=nullable_uuid,
                                    accountCustomFields=custom_values, contactCustomFields=custom_values,
                                    dealCustomFields=custom_values)
schemas['ConversionDraft']['required'] = ['version', 'pipelineId', 'dealTitle']
schemas['ConversionDraft']['description'] = (
    'Select an existing account with an optional contact linked to that account, or omit both for new records. '
    'Custom field inputs apply only to newly created records.')
schemas['ConversionView'] = record(leadId=uuid, version=version, status=dict(text,enum=['NEW','QUALIFIED','CONVERTED']),
                                   accountId=nullable_uuid, contactId=nullable_uuid, dealId=nullable_uuid)
schemas['LeadDraft'] = record(**lead_fields, unassigned={'type': 'boolean'}, customFields=custom_values)
schemas['LeadDraft']['required'] = ['name','source','channel','provenance','permissionBasis']
schemas['LeadView'] = record(id=uuid, **lead_fields, verification=dict(text, enum=['UNVERIFIED']),
                             createdAt=dict(text, format='date-time'), merged={'type':'boolean'}, possibleDuplicate={'type':'boolean'},
                             version=version, ownerId=nullable_uuid, archivedAt=nullable_timestamp, converted={'type':'boolean'}, optedOut={'type':'boolean'})
schemas['LeadEdit'] = record(version=version, **{field: lead_fields[field] for field in ('name','company','email','phone','domain')})
schemas['LeadEdit']['properties']['customFields'] = custom_values
schemas['LeadArchive'] = record(version=version)
evidence = dict(text, minLength=8, maxLength=500)
schemas['LeadPermission'] = record(version=version, permissionBasis=lead_fields['permissionBasis'], evidence=evidence)
schemas['DuplicateCandidate'] = record(
    id=uuid,name=text,company=text,
    reason=dict(text, enum=['SAME_EMAIL','SAME_PHONE','SAME_DOMAIN','SAME_COMPANY','SIMILAR_COMPANY'])
)
schemas['MergeLead'] = record(survivorId=uuid,confirmation=dict(text, enum=['MERGE']))
schemas['LeadMerged'] = record(sourceId=uuid,survivorId=uuid)
schemas['CustomerCreated'] = record(id=uuid)
schemas['CustomerError'] = record(code=text,message=text,request_id=uuid,field=text)
schemas['RecordArchive'] = record(version=version)
customer_fields = {
    'Account': {
        'name': lead_fields['name'], 'domain': lead_fields['domain'], 'industry': dict(text, maxLength=120),
        'location': dict(text, maxLength=160), 'serviceFit': dict(text, maxLength=500),
    },
    'Contact': {
        'name': lead_fields['name'], 'email': lead_fields['email'], 'phone': lead_fields['phone'],
        'accountId': nullable_uuid, 'provenance': lead_fields['provenance'],
    },
}
for model, fields in customer_fields.items():
    required = ['name'] if model == 'Account' else ['name', 'provenance']
    schemas[model+'Draft'] = record(**fields, unassigned={'type':'boolean'}, customFields=custom_values)
    schemas[model+'Draft']['required'] = required
    schemas[model+'Edit'] = record(**fields, version=version, customFields=custom_values)
    schemas[model+'Edit']['required'] = required + ['version']
    schemas[model+'View'] = record(id=uuid, **fields, ownerId=nullable_uuid, version=version,
                                   createdAt=dict(text, format='date-time'), archivedAt=nullable_timestamp)
schemas['ContactView']['properties']['optedOut'] = {'type':'boolean'}
schemas['ContactView']['required'].append('optedOut')
reason = dict(text, minLength=1, maxLength=500)
opt_out_channel = dict(text, enum=['EMAIL','PHONE','LIVE_CALL','WEB','IN_PERSON','OTHER'])
schemas['OptOut'] = record(channel=opt_out_channel, reason=reason)
schemas['OutreachRestore'] = record(reason=reason, evidence=evidence)
schemas['OutreachStatus'] = record(optedOut={'type':'boolean'}, cancelledRuns={'type':'integer','minimum':0},
    inFlight={'type':'integer','minimum':0,'description':'Messages already handed to the provider when the opt-out was saved.'})
schemas['OutreachEvent'] = record(id=uuid, operation=dict(text,enum=['OPTED_OUT','RESTORED']), channel=text, reason=text,
    evidence=text, actor=text, createdAt=dict(text,format='date-time'))
agent_mode = dict(text, enum=['ENQUIRY','EMAIL','VOICE','PROPOSAL','PROJECT','HANDOVER'])
schemas['AgentActivity'] = record(id=uuid,record=uuid,title=text,mode=text,status=text,dueAt=dict(text,format='date-time'),version=version)
schemas['VoiceTurn']=record(pcm=dict(text,maxLength=640000),context=dict(text,maxLength=1200),consent={'type':'boolean'})
schemas['VoiceAnswer']=record(heard=text,reply=text,wav=text,handoff={'type':'boolean'},optOut={'type':'boolean'})
schemas['AgentAudio'] = record(wav=text)
schemas['AgentRequest'] = record(mode=agent_mode,version=version,delayMinutes={'type':'integer','minimum':0,'maximum':10080})
schemas['AgentReview'] = record(mode=agent_mode,decision=dict(text,enum=['APPROVED','REJECTED','CANCELLED']),draft=dict(text,maxLength=3000))
schemas['AgentRun'] = record(id=uuid,status=dict(text,enum=['QUEUED','RUNNING','REVIEW','APPROVED','REJECTED','CANCELLED','FAILED']),
    draft=text,revision=text,version=version,dueAt=dict(text,format='date-time'),createdAt=dict(text,format='date-time'),model=text,tokens={'type':'integer'},
    failure=dict(text,enum=['','MODEL_UNAVAILABLE','INVALID_OUTPUT','RECORD_CHANGED','ACCESS_LOST','TIMED_OUT']))
schemas['MailStatus']=record(available={'type':'boolean'},connected={'type':'boolean'},sender=text)
schemas['MailLink']=record(url=text)
schemas['MailApproval']=record(draft=dict(text,maxLength=3000),recipient=email,evidence=dict(text,minLength=8,maxLength=300))
schemas['Delivery']=record(state=text,recipient=text)
routes = [
    ('GET','/workspaces/{id}/outreach/{kind}/{record}','outreachHistory',None,collection('OutreachEvent')),
    ('POST','/workspaces/{id}/outreach/{kind}/{record}/opt-out','recordOptOut','OptOut',ref('OutreachStatus')),
    ('POST','/workspaces/{id}/outreach/{kind}/{record}/restore','restoreOutreach','OutreachRestore',ref('OutreachStatus')),
    ('PATCH','/workspaces/{id}/leads/{lead}/permission','changePermission','LeadPermission',ref('LeadView')),
    ('POST','/workspaces/{id}/agents/{record}/{run}/conversation','converse','VoiceTurn',ref('VoiceAnswer')),
    ('GET','/workspaces/{id}/gmail','mailbox',None,ref('MailStatus')),
    ('POST','/workspaces/{id}/gmail/connect','connectMailbox',None,ref('MailLink')),
    ('GET','/gmail/callback','gmailCallback',None,None),
    ('DELETE','/workspaces/{id}/gmail','disconnectMailbox',None,None),
    ('GET','/workspaces/{id}/agents/{record}/{run}/email','delivery',None,ref('Delivery')),
    ('POST','/workspaces/{id}/agents/{record}/{run}/email','approveFollowUp','MailApproval',ref('Delivery')),
    ('GET','/workspaces/{id}/agents','agentActivity',None,dict(collection('AgentActivity'),maxItems=30)),
    ('POST','/workspaces/{id}/agents/{record}/{run}/voice','renderVoice',None,ref('AgentAudio')),
    ('GET','/workspaces/{id}/agents/{record}','agentHistory',None,dict(collection('AgentRun'),maxItems=20)),
    ('POST','/workspaces/{id}/agents/{record}','startAgent','AgentRequest',ref('AgentRun')),
    ('POST','/workspaces/{id}/agents/{record}/{run}','reviewAgent','AgentReview',ref('AgentRun')),
    ('GET', '/session', 'session', None, ref('Session')),
    ('POST', '/workspaces', 'create', 'Create', ref('Created')),
    ('PATCH', '/workspaces/{id}', 'configureWorkspace', 'WorkspaceSettings', ref('Workspace')),
    ('GET', '/workspaces/{id}/members', 'members', None, collection('Member')),
    ('POST', '/workspaces/{id}/members', 'invite', 'Invite', ref('Created')),
    ('POST', '/workspaces/{id}/accept', 'accept', 'Accept', ref('Created')),
    ('GET', '/workspaces/{id}/teams', 'listTeams', None, collection('TeamView')),
    ('POST', '/workspaces/{id}/teams', 'createTeam', 'TeamDraft', ref('TeamView')),
    ('PUT', '/workspaces/{id}/teams/{team}', 'editTeam', 'TeamEdit', ref('TeamView')),
    ('GET', '/workspaces/{id}/access/{kind}/{record}', 'getRecordAccess', None, ref('RecordAccess')),
    ('PUT', '/workspaces/{id}/access/{kind}/{record}', 'editRecordAccess', 'RecordAccess', ref('RecordAccess')),
    ('GET', '/workspaces/{id}/fields/{kind}', 'listFields', None, dict(collection('FieldView'),maxItems=20)),
    ('POST', '/workspaces/{id}/fields/{kind}', 'createField', 'FieldDraft', ref('FieldView')),
    ('PUT', '/workspaces/{id}/fields/{kind}/{field}', 'editField', 'FieldEdit', ref('FieldView')),
    ('GET', '/workspaces/{id}/fields/{kind}/records/{record}', 'getFieldValues', None, custom_values),
    ('GET', '/workspaces/{id}/deals', 'listDeals', None, collection('DealView')),
    ('POST', '/workspaces/{id}/deals', 'createDeal', 'DealDraft', ref('DealView')),
    ('GET', '/workspaces/{id}/deals/{deal}', 'getDeal', None, ref('DealView')),
    ('PUT', '/workspaces/{id}/deals/{deal}', 'editDeal', 'DealEdit', ref('DealView')),
    ('PATCH', '/workspaces/{id}/deals/{deal}', 'moveDeal', 'DealMove', ref('DealView')),
    ('POST', '/workspaces/{id}/deals/{deal}/archive', 'archiveDeal', 'DealArchive', ref('DealView')),
    ('GET', '/workspaces/{id}/deals/{deal}/history', 'dealHistory', None, collection('DealHistory')),
    ('GET', '/workspaces/{id}/pipelines', 'listPipelines', None, collection('PipelineView')),
    ('POST', '/workspaces/{id}/pipelines', 'createPipeline', 'PipelineDraft', ref('PipelineView')),
    ('PUT', '/workspaces/{id}/pipelines/{pipeline}', 'editPipeline', 'PipelineEdit', ref('PipelineView')),
    ('POST', '/workspaces/{id}/leads', 'createLead', 'LeadDraft', ref('LeadCreated')),
    ('GET', '/workspaces/{id}/leads', 'listLeads', None, collection('LeadView')),
    ('GET', '/workspaces/{id}/leads/{lead}', 'getLead', None, ref('LeadView')),
    ('PATCH', '/workspaces/{id}/leads/{lead}', 'editLead', 'LeadEdit', ref('LeadView')),
    ('POST', '/workspaces/{id}/leads/{lead}/archive', 'archiveLead', 'LeadArchive', ref('LeadView')),
    ('GET', '/workspaces/{id}/leads/{lead}/candidates', 'leadCandidates', None,
     dict(collection('DuplicateCandidate'), maxItems=10)),
    ('POST', '/workspaces/{id}/leads/{lead}/merge', 'mergeLead', 'MergeLead', ref('LeadMerged')),
    ('POST', '/workspaces/{id}/leads/{lead}/qualification', 'qualifyLead', 'Qualification', ref('ConversionView')),
    ('GET', '/workspaces/{id}/leads/{lead}/conversion', 'getConversion', None, ref('ConversionView')),
    ('POST', '/workspaces/{id}/leads/{lead}/conversion', 'convertLead', 'ConversionDraft', ref('ConversionView')),
    ('DELETE', '/workspaces/{id}/members/{member}', 'revoke', None, None)
]
for model in customer_fields:
    path = '/workspaces/{id}/'+model.lower()+'s'
    view = model+'View'
    routes.extend([
        ('POST', path, 'create'+model, model+'Draft', ref('CustomerCreated')),
        ('GET', path, 'list'+model+'s', None, collection(view)),
        ('GET', path+'/{record}', 'get'+model, None, ref(view)),
        ('PUT', path+'/{record}', 'edit'+model, model+'Edit', ref(view)),
        ('POST', path+'/{record}/archive', 'archive'+model, 'RecordArchive', ref(view)),
    ])
customer_create = {'createAccount', 'createContact'}
customer_edit = {'editAccount', 'archiveAccount', 'editContact', 'archiveContact'}
record_lists = {'listLeads', 'listAccounts', 'listContacts', 'listDeals'}
deal_edit = {'editDeal','moveDeal','archiveDeal'}
access_edit = {'editTeam', 'editRecordAccess'}
record_kind = dict(text, enum=['leads','accounts','contacts','deals'])
paths = {}


def json_body(schema):
    return {'content': {'application/json': {'schema': schema}}}


def parameter(field, location, schema):
    return {'name': field, 'in': location, 'required': location != 'query', 'schema': schema}


for verb, path, action, body, response in routes:
    args = [parameter(p, 'path', record_kind if p=='kind' else uuid) for p in re.findall(r'{(\w+)}', path)]
    if action in {'members', 'session', 'listTeams', 'listPipelines'} | record_lists:
        args.append(parameter('after', 'query', uuid))
    if action in record_lists:
        args.extend([
            parameter('state', 'query', dict(text, enum=['ACTIVE','ARCHIVED','ALL'], default='ACTIVE')),
            parameter('ownership', 'query', dict(text, enum=['ALL','UNASSIGNED'], default='ALL')),
            parameter('limit', 'query', {'type':'integer', 'minimum':1, 'maximum':100, 'default':25}),
        ])
    if action == 'listDeals':
        args.extend([parameter('pipelineId','query',uuid), parameter('stageId','query',uuid)])
    if action == 'dealHistory':
        args.append(parameter('after','query',dict(version,description='Return up to 100 events older than this version, newest first.')))
    if action == 'agentHistory':
        args.append(dict(parameter('mode','query',agent_mode),required=True))
    if action == 'session':
        args.append(parameter('focus', 'query', uuid))
    if action == 'members':
        args.append(parameter('q', 'query', dict(text, maxLength=254)))
    if verb != 'GET':
        args.append(parameter('X-CSRF-TOKEN', 'header', text))
    op = {'operationId': action, 'parameters': args}
    if body:
        if action not in {'configureWorkspace','recordOptOut','restoreOutreach','changePermission','converse','approveFollowUp','reviewAgent','editLead', 'archiveLead', 'editField', 'editPipeline', 'qualifyLead'} | customer_edit | access_edit | deal_edit:
            args.append(parameter('Idempotency-Key', 'header', uuid))
        op['requestBody'] = dict(json_body(ref(body)), required=True)
    success = {'200': dict(json_body(response), description='Success')} if response else {'204': {'description': 'Revoked'}}
    if action=='gmailCallback':
        args.extend(dict(parameter(k,'query',text),required=True) for k in ('code','state'))
        success={'303':{'description':'Return to CRM'}}
    op['responses'] = dict(success, default=dict(json_body(ref('Error')), description='Request denied or failed'))
    if action == 'createLead':
        op['responses']['201'] = op['responses'].pop('200')
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('LeadError')]}),
                                     description='Invalid input')
    if action == 'mergeLead':
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('LeadError')]}),
                                     description='Invalid selection or missing explicit confirmation')
    if action in {'outreachHistory','recordOptOut','restoreOutreach'}:
        args[1]['schema'] = dict(text, enum=['leads','contacts'])
        op['responses']['403'] = dict(json_body(ref('Error')), description='Sales access required. Owner or administrator for history and restore')
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable workspace or record')
    if action == 'restoreOutreach':
        op['responses']['409'] = dict(json_body(ref('Error')), description='No active opt-out')
    if action in {'editLead', 'archiveLead', 'changePermission'}:
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('LeadError')]}),
                                     description='Invalid record or version')
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version or inactive lead')
    if action in customer_create | {'createTeam', 'createField', 'createPipeline', 'convertLead', 'createDeal'}:
        op['responses']['201'] = op['responses'].pop('200')
    if action in deal_edit | {'createDeal','listDeals','getDeal','dealHistory'}:
        op['responses']['400'] = dict(json_body(ref('Error')), description='Invalid deal, pagination or stage close input')
        op['responses']['403'] = dict(json_body(ref('Error')), description='Insufficient sales or assignment permissions')
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable record, stage, cursor or workspace')
    if action in deal_edit | {'createDeal'}:
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, incompatible link, inactive record, unchanged stage or conflicting replay')
    if action in {'getConversion', 'qualifyLead', 'convertLead'}:
        op['responses']['403'] = dict(json_body(ref('Error')), description='Sales access required')
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable workspace, record, field or pipeline')
    if action in {'qualifyLead', 'convertLead'}:
        op['responses']['400'] = dict(json_body(ref('Error')), description='Invalid qualification or conversion input')
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, inactive lead, incompatible links or conflicting replay')
    if action in {'listPipelines', 'createPipeline', 'editPipeline'}:
        op['responses']['403'] = dict(json_body(ref('Error')), description='Sales access for reading, owner or administrator for writing')
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable workspace, pipeline, cursor or stage')
    if action in {'createPipeline', 'editPipeline'}:
        op['responses']['400'] = dict(json_body(ref('Error')), description='Invalid name, stage order, outcome, probability or version')
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, duplicate name, conflicting replay or incompatible stage change')
    if action in {'createField', 'editField', 'listFields', 'getFieldValues'}:
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable workspace, kind, field or record')
        op['responses']['403'] = dict(json_body(ref('Error')), description='Insufficient field permissions')
    if action in {'createField', 'editField'}:
        op['responses']['400'] = dict(json_body(ref('Error')), description='Invalid field definition')
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, duplicate, incompatible change or field limit')
    if action in access_edit | {'listTeams', 'createTeam', 'getRecordAccess'}:
        op['responses']['403'] = dict(json_body(ref('Error')), description='Owner or administrator required')
        op['responses']['404'] = dict(json_body(ref('Error')), description='Unavailable workspace, record, team or member')
    if action in access_edit | {'createTeam'}:
        op['responses']['400'] = dict(json_body(ref('Error')), description='Invalid name, membership list or version')
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, inactive record or conflicting replay')
    if action in customer_create | customer_edit | {'listAccounts', 'listContacts'}:
        op['responses']['400'] = dict(json_body({'oneOf': [ref('Error'), ref('CustomerError')]}),
                                     description='Invalid record, version or pagination parameters')
    if action in customer_create | customer_edit:
        op['responses']['409'] = dict(json_body(ref('Error')), description='Stale version, inactive record or conflicting replay')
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
    signature = re.search(r'record '+model+r'\((.*?)\)(?: implements \w+)? \{', controller+service, re.S).group(1)
    fields = [part.split()[-1] for part in signature.split(',')] if signature else []
    if fields != list(schema['properties']):
        sys.exit('Wire record drift: '+model)
content = json.dumps(spec, indent=2)+'\n'
if '--check' in sys.argv:
    if output.read_text() != content:
        sys.exit('Regenerate with python3 scripts/contract.py and review the API changes')
else:
    output.write_text(content, newline="\n")
