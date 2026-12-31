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
for folder, names in {'privacy': ('PrivacyController','PrivacyService'), 'reports': ('ReportController','ReportService'), 'activity': ('ActivityController','ActivityService','TaskService'), 'search': ('SearchController','SearchService'),
                      'leads': ('ImportController','ImportService'), 'audit': ('DataController','DataService')}.items():
    for source in names:
        content = (java.parent / folder / (source + '.java')).read_text(encoding='utf8')
        controller, service = (controller + content, service) if source.endswith('Controller') else (controller, service + content)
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
    'Workspace': record(id=uuid, name=name, role=role, timeZone=text, retentionMonths={'anyOf':[{'type':'integer','minimum':1,'maximum':120}, {'type':'null'}]},
        closesAt={'anyOf':[dict(text, format='date-time'), {'type':'null'}]}, version={'type':'integer','minimum':1}),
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
                              customFields=custom_values, unassigned={'type':'boolean'}, details=dict(text,maxLength=2000), requirements=dict(text,maxLength=2000), deliveryTeam=dict(text,maxLength=200))
schemas['DealDraft']['required'] = ['title','pipelineId']
schemas['DealDraft']['description'] = 'Provide both active customer links or provide deal details, client requirements, and delivery team. Only administrators and owners may create unassigned deals.'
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
                             archivedAt=nullable_timestamp, version=version, details={'type':['string','null']}, requirements={'type':['string','null']}, deliveryTeam={'type':['string','null']})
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
timestamp = dict(text, format='date-time')
sales_kind = dict(text, enum=['leads','accounts','contacts','deals'])
nullable_kind = {'anyOf': [sales_kind, {'type':'null'}]}
count = {'type':'integer','minimum':0}
schemas['ContactCandidate'] = record(id=uuid, kind=dict(text,enum=['contacts','leads']), name=text, detail=text,
                                     reason=dict(text,enum=['SAME_EMAIL','SAME_PHONE','SAME_COMPANY','SIMILAR_NAME']))
activity = dict(type=dict(text,enum=['NOTE','CALL','MEETING']), subject=dict(text,minLength=1,maxLength=160), body=dict(text,maxLength=4000), occurredAt=timestamp)
schemas['ActivityDraft'] = record(**activity)
schemas['ActivityDraft']['required'] = ['type','subject','occurredAt']
schemas['ActivityView'] = record(id=uuid, kind=sales_kind, recordId=uuid, **activity, actor=text, createdAt=timestamp)
task = dict(title=dict(text,minLength=1,maxLength=160), details=dict(text,maxLength=2000), type=dict(text,enum=['CALL','EMAIL','MEETING','TODO']),
            priority=dict(text,enum=['LOW','NORMAL','HIGH']), dueDate=dict(text,format='date'))
task_status = dict(text, enum=['OPEN','DONE','CANCELLED'])
schemas['TaskDraft'] = record(**task, assigneeId=uuid, kind=sales_kind, recordId=uuid)
schemas['TaskDraft']['required'] = ['title','type','priority','dueDate']
schemas['TaskDraft']['description'] = 'Assigned to the caller unless assigneeId is given. Send kind and recordId together to link a record.'
schemas['TaskEdit'] = record(version=version, **task, assigneeId=uuid)
schemas['TaskMove'] = record(version=version, status=task_status)
schemas['TaskView'] = record(id=uuid, **task, status=task_status, overdue={'type':'boolean'}, assigneeId=uuid, assignee=text, kind=nullable_kind,
                             recordId=nullable_uuid, recordTitle={'type':['string','null']}, createdAt=timestamp, completedAt=nullable_timestamp, version=version)
schemas['Assignee'] = record(id=uuid, email=text)
schemas['TaskCounts'] = record(overdue=count, today=count, upcoming=count)
schemas['SearchQuery'] = record(text=dict(text,minLength=2,maxLength=100), kind=sales_kind, archived={'type':'boolean'})
schemas['SearchQuery']['required'] = ['text']
schemas['SearchHit'] = record(id=uuid, title=text, detail=text, archived={'type':'boolean'})
schemas['SearchGroup'] = record(kind=sales_kind, total=count, hits=dict(collection('SearchHit'),maxItems=25))
schemas['ImportMapping'] = record(version=version, columns={'type':'object','additionalProperties':{'type':'integer','minimum':0,'maximum':49},
    'description':'Zero-based column for each field. Fields are name, company, email, phone, domain, provenance or a custom field ID. name is required.'},
    source=lead_fields['source'], channel=lead_fields['channel'], permissionBasis=lead_fields['permissionBasis'], provenance=dict(text,minLength=1,maxLength=300))
schemas['ImportStart'] = record(version=version, skipDuplicates={'type':'boolean'})
schemas['ImportView'] = record(id=uuid, fileName=text, headers={'type':'array','items':text},
    status=dict(text,enum=['UPLOADED','CHECKED','QUEUED','RUNNING','DONE','FAILED','CANCELLED']), total=count, valid=count, invalid=count, duplicates=count,
    optedOut=count, imported=count, rejected=count, failure=dict(text,enum=['','ACCESS_LOST','TIMED_OUT','LIMIT_REACHED']), createdAt=timestamp, finishedAt=nullable_timestamp, version=version)
schemas['ImportRow'] = record(rowNumber={'type':'integer','minimum':1}, state=text, field=text, message=text, cells={'type':'array','items':text})
nullable_months = {'type':['integer','null'],'minimum':1,'maximum':120}
schemas['EraseRequest'] = record(confirmation=dict(text,enum=['ERASE']))
schemas['RetentionRequest'] = record(version=version, months=nullable_months)
schemas['ClosureRequest'] = record(version=version, confirmation=dict(text,description='The exact workspace name. Not needed to cancel.'))
schemas['ClosureRequest']['required'] = ['version']
schemas['WorkspaceUse'] = record(records=count, recordLimit=count, members=count, memberLimit=count)
schemas['StageTotal'] = record(pipeline=text, stage=text, deals=count)
schemas['Revenue'] = record(currency=text, amount=dict(text,description='Decimal string. Currencies are never combined.'), deals=count)
schemas['SourceTotal'] = record(source=text, leads=count, converted=count)
schemas['StaleDeal'] = record(id=uuid, title=text, stage=text, lastActivity=dict(text,format='date'))
schemas['Dashboard'] = record(**{'from':dict(text,format='date')}, to=dict(text,format='date'), open=collection('StageTotal'), won=collection('Revenue'),
    wonDeals=count, lostDeals=count, sources=collection('SourceTotal'), overdueTasks=count, staleDeals=count, stale=dict(collection('StaleDeal'),maxItems=10))
schemas['ExportRequest'] = record(state=dict(text,enum=['ACTIVE','ARCHIVED','ALL']))
schemas['AuditEvent'] = record(id=uuid, at=timestamp, operation=text, kind=text, resourceId=uuid, person=text,
    changedFields={'type':'array','items':text}, detail=text, requestId=nullable_uuid)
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
    ('GET','/workspaces/{id}/dashboard','dashboard',None,ref('Dashboard')),
    ('GET','/workspaces/{id}/usage','workspaceUse',None,ref('WorkspaceUse')),
    ('POST','/workspaces/{id}/erasures/{kind}/{record}','erasePerson','EraseRequest',None),
    ('PUT','/workspaces/{id}/retention','setRetention','RetentionRequest',ref('Workspace')),
    ('POST','/workspaces/{id}/closure','closeWorkspace','ClosureRequest',ref('Workspace')),
    ('POST','/workspaces/{id}/closure/cancel','cancelClosure','ClosureRequest',ref('Workspace')),
    ('POST','/workspaces/{id}/archive','exportWorkspace',None,None),
    ('GET','/workspaces/{id}/contacts/{record}/candidates','contactCandidates',None,dict(collection('ContactCandidate'),maxItems=10)),
    ('GET','/workspaces/{id}/activities/{kind}/{record}','timeline',None,collection('ActivityView')),
    ('POST','/workspaces/{id}/activities/{kind}/{record}','addActivity','ActivityDraft',ref('ActivityView')),
    ('GET','/workspaces/{id}/tasks','listTasks',None,collection('TaskView')),
    ('GET','/workspaces/{id}/task-counts','taskCounts',None,ref('TaskCounts')),
    ('GET','/workspaces/{id}/assignees','taskAssignees',None,dict(collection('Assignee'),maxItems=200)),
    ('POST','/workspaces/{id}/tasks','createTask','TaskDraft',ref('TaskView')),
    ('GET','/workspaces/{id}/tasks/{task}','getTask',None,ref('TaskView')),
    ('PUT','/workspaces/{id}/tasks/{task}','editTask','TaskEdit',ref('TaskView')),
    ('PATCH','/workspaces/{id}/tasks/{task}','moveTask','TaskMove',ref('TaskView')),
    ('POST','/workspaces/{id}/search','searchRecords','SearchQuery',dict(collection('SearchGroup'),maxItems=4)),
    ('POST','/workspaces/{id}/imports','uploadImport',None,ref('ImportView')),
    ('GET','/workspaces/{id}/imports','listImports',None,dict(collection('ImportView'),maxItems=20)),
    ('GET','/workspaces/{id}/imports/{job}','getImport',None,ref('ImportView')),
    ('GET','/workspaces/{id}/imports/{job}/rows','importRows',None,collection('ImportRow')),
    ('POST','/workspaces/{id}/imports/{job}/check','checkImport','ImportMapping',ref('ImportView')),
    ('POST','/workspaces/{id}/imports/{job}/start','startImport','ImportStart',ref('ImportView')),
    ('POST','/workspaces/{id}/imports/{job}/cancel','cancelImport',None,ref('ImportView')),
    ('POST','/workspaces/{id}/imports/{job}/retry','retryImport',None,ref('ImportView')),
    ('POST','/workspaces/{id}/exports/{kind}','exportRecords','ExportRequest',None),
    ('GET','/workspaces/{id}/audit','auditEvents',None,collection('AuditEvent')),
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
    if action in {'members', 'session', 'listTeams', 'listPipelines'}:
        args.append(parameter('after', 'query', uuid))
    signed_lists = record_lists | {'timeline','listTasks','importRows','auditEvents'}
    if action in signed_lists:
        args.append(parameter('after', 'query', dict(text, minLength=80, maxLength=80,
            description='The X-Next-Cursor value of the previous page. It is valid only for the same person, workspace, list and filters.')))
    if action in signed_lists - record_lists:
        args.append(parameter('limit', 'query', {'type':'integer','minimum':1,'maximum':100,'default':50 if action=='auditEvents' else 25}))
    if action in {'listTasks','taskCounts'}:
        args.append(parameter('owner','query',dict(text,enum=['MINE','ALL'],default='MINE')))
    if action == 'listTasks':
        args.extend([parameter('status','query',dict(text,enum=['OPEN','DONE','CANCELLED','ALL'],default='OPEN')),
                     parameter('due','query',dict(text,enum=['ALL','OVERDUE','TODAY','UPCOMING'],default='ALL')),
                     parameter('kind','query',sales_kind), parameter('record','query',uuid)])
    if action == 'importRows':
        args.append(dict(parameter('state','query',dict(text,enum=['INVALID','DUPLICATE','REJECTED','VALID','NEW'])),required=True))
    if action == 'auditEvents':
        args.append(parameter('area','query',dict(text,enum=['members','leads','contacts','accounts','deals','tasks','access','settings','outreach','data'])))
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
        if action not in {'erasePerson','setRetention','closeWorkspace','cancelClosure','configureWorkspace','editTask','moveTask','searchRecords','checkImport','startImport','exportRecords','recordOptOut','restoreOutreach','changePermission','converse','approveFollowUp','reviewAgent','editLead', 'archiveLead', 'editField', 'editPipeline', 'qualifyLead'} | customer_edit | access_edit | deal_edit:
            args.append(parameter('Idempotency-Key', 'header', uuid))
        op['requestBody'] = dict(json_body(ref(body)), required=True)
    success = {'200': dict(json_body(response), description='Success')} if response else {'204': {'description': 'Revoked'}}
    if action in signed_lists:
        success['200']['headers'] = {'X-Next-Cursor': {'description':'Present when another page exists.','schema':text}}
    if action == 'uploadImport':
        args.extend([parameter('Idempotency-Key','header',uuid), parameter('X-File-Name','header',dict(text,description='Percent-encoded UTF-8 file name.'))])
        op['requestBody'] = {'required':True,'content':{'text/csv':{'schema':dict(text,description='UTF-8 CSV with a header row, up to 5 MiB, 10,000 rows and 50 columns.')}}}
    if action == 'dashboard':
        args.append(parameter('days','query',{'type':'integer','enum':[30,90,365],'default':30}))
    if action == 'erasePerson':
        success = {'204':{'description':'The person and everything linked to them was erased. This cannot be undone'}}
    if action == 'exportWorkspace':
        success = {'200':{'description':'ZIP archive of the workspace, for owners','content':{'application/zip':{'schema':dict(text,format='binary')}}}}
    if action == 'exportRecords':
        success = {'200':{'description':'CSV file with formula-safe cells','content':{'text/csv':{'schema':text}}}}
    if action == 'editTask':
        success['204'] = {'description':'Reassigned to someone else. The caller can no longer see the task'}
    if action in {'uploadImport','addActivity','createTask'}:
        success = {'201': success['200']}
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
    signature = re.sub(r'<[^<>]*>', '', signature)  # Commas inside generics do not separate components.
    fields = [part.split()[-1] for part in signature.split(',')] if signature else []
    if fields != list(schema['properties']):
        sys.exit('Wire record drift: '+model)
content = json.dumps(spec, indent=2)+'\n'
if '--check' in sys.argv:
    if output.read_text(encoding='utf8') != content:
        sys.exit('Regenerate with python3 scripts/contract.py and review the API changes')
else:
    output.write_text(content, newline="\n")
