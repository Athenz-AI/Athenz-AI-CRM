package ai.athenz.crm.customers;

import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.fields.FieldService.FieldValue;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static ai.athenz.crm.customers.CustomerData.*;
import static ai.athenz.crm.customers.CustomerService.Kind.*;

@Service
@Transactional
class ConversionService {
    record Qualification(Long version) {}
    record ConversionDraft(Long version,UUID pipelineId,String dealTitle,UUID accountId,UUID contactId,
                           List<FieldValue> accountCustomFields,List<FieldValue> contactCustomFields,List<FieldValue> dealCustomFields) {}
    record ConversionView(UUID leadId,long version,String status,UUID accountId,UUID contactId,UUID dealId) {}
    private record Source(long version,boolean qualified,boolean inactive,boolean converted,
                          String name,String company,String domain,String email,String phone,String provenance) {}
    private record Receipt(UUID leadId,byte[] fingerprint) {}
    private record EntryStage(long version,UUID id) {}

    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final CustomerService customers;
    private final FieldService fields;

    ConversionService(JdbcClient db,WorkspaceService workspaces,CustomerService customers,FieldService fields) {
        this.db = db;
        this.workspaces = workspaces;
        this.customers = customers;
        this.fields = fields;
    }

    public ConversionView status(Principal user,UUID tenant,UUID lead) {
        if (!workspaces.scopeWorkspace(user,tenant,false).canAccessLeads()) throw denied();
        return result(tenant,lead);
    }

    private ConversionView result(UUID tenant,UUID lead) {
        // Each link is projected through the target's own row policy, including on replay.
        return db.sql("""
            select l.id as lead_id,l.version,
              case when r.lead_id is not null then 'CONVERTED'
                   when l.qualified_at is not null then 'QUALIFIED' else 'NEW' end as status,
              a.id as account_id,c.id as contact_id,d.id as deal_id
            from leads l
            left join lead_conversions r on r.tenant_id=l.tenant_id and r.lead_id=l.id
            left join accounts a on a.tenant_id=r.tenant_id and a.id=r.account_id
            left join contacts c on c.tenant_id=r.tenant_id and c.id=r.contact_id
            left join deals d on d.tenant_id=r.tenant_id and d.id=r.deal_id
            where l.tenant_id=? and l.id=?
            """).param(tenant).param(lead).query(ConversionView.class).optional().orElseThrow(ConversionService::missing);
    }

    private Source source(Principal user,UUID tenant,UUID lead,UUID requestId) {
        if (!workspaces.scopeWorkspace(user,tenant,true).canAccessLeads()) throw denied();
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        return db.sql("""
            select l.version,l.qualified_at is not null as qualified,
                   (l.archived_at is not null or l.merged_at is not null) as inactive,
                   exists(select from lead_conversions r where r.tenant_id=l.tenant_id and r.lead_id=l.id) as converted,
                   l.name,l.company,l.domain,l.email,l.phone,l.provenance
            from leads l where l.tenant_id=? and l.id=?
            """).param(tenant).param(lead).query(Source.class).optional().orElseThrow(ConversionService::missing);
    }

    public ConversionView qualify(Principal user,UUID tenant,UUID lead,Qualification input,UUID requestId) {
        Source source = source(user,tenant,lead,requestId);
        if (input.version()==null || input.version()<1) throw invalid();
        if (source.inactive() || source.converted() || source.version()!=input.version()) throw conflict();
        if (!source.qualified()) {
            int updated = db.sql("""
                update leads set qualified_at=clock_timestamp(),version=version+1
                where tenant_id=? and id=? and version=? and qualified_at is null and archived_at is null and merged_at is null
                """).param(tenant).param(lead).param(input.version()).update();
            if (updated!=1) throw conflict();
        }
        return result(tenant,lead);
    }

    public ConversionView convert(Principal user,UUID tenant,UUID lead,ConversionDraft input,UUID key,UUID requestId) {
        Source source = source(user,tenant,lead,requestId);
        String title = validate(input);
        byte[] fingerprint = fingerprint(lead,input,title);
        var prior = db.sql("""
            select lead_id,fingerprint from lead_conversions
            where tenant_id=? and actor=actor_id() and request_key=?
            """).param(tenant).param(key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!lead.equals(prior.get().leadId()) || !MessageDigest.isEqual(prior.get().fingerprint(),fingerprint)) throw conflict();
            return result(tenant,lead);
        }
        if (source.inactive() || source.converted() || !source.qualified() || source.version()!=input.version()) throw conflict();
        EntryStage stage = db.sql("""
            select s.version,s.id from pipeline_stages s join pipelines p
              on p.tenant_id=s.tenant_id and p.id=s.pipeline_id and p.version=s.version
            where p.tenant_id=? and p.id=? and s.position=1 and s.outcome='OPEN'
            """).param(tenant).param(input.pipelineId()).query(EntryStage.class).optional().orElseThrow(ConversionService::missing);
        UUID account = account(user,tenant,input,source,requestId);
        UUID contact = contact(user,tenant,input,source,account,requestId);
        UUID deal = db.sql("""
            insert into deals(tenant_id,owner_id,created_by,title,account_id,contact_id,pipeline_id,pipeline_version,stage_id)
            values (:tenant,(select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE'),
                    actor_id(),:title,:account,:contact,:pipeline,:revision,:stage) returning id
            """).param("tenant",tenant).param("title",title).param("account",account).param("contact",contact)
            .param("pipeline",input.pipelineId()).param("revision",stage.version()).param("stage",stage.id()).query(UUID.class).single();
        fields.save(tenant,"deals",deal,input.dealCustomFields());
        int updated = db.sql("""
            update leads set version=version+1
            where tenant_id=? and id=? and version=? and qualified_at is not null and archived_at is null and merged_at is null
            """).param(tenant).param(lead).param(input.version()).update();
        if (updated!=1) throw conflict();
        db.sql("""
            insert into lead_conversions(tenant_id,lead_id,account_id,contact_id,deal_id,actor,request_key,fingerprint,request_id)
            values (?,?,?,?,?,actor_id(),?,?,?)
            """).param(tenant).param(lead).param(account).param(contact).param(deal)
            .param(key).param(fingerprint).param(requestId).update();
        return result(tenant,lead);
    }

    private UUID account(Principal user,UUID tenant,ConversionDraft input,Source source,UUID requestId) {
        if (input.accountId()!=null) {
            var account = customers.detail(user,tenant,ACCOUNT,AccountView.class,input.accountId());
            if (account.archivedAt()!=null) throw conflict();
            return account.id();
        }
        String name = source.company().isBlank() ? source.name() : source.company();
        if (name.length()>120) name = name.substring(0,Character.isHighSurrogate(name.charAt(119)) ? 119 : 120);
        var draft = new AccountDraft(name,source.domain(),"","","",false,input.accountCustomFields());
        return customers.create(user,tenant,ACCOUNT,false,draft::profile,draft.customFields(),UUID.randomUUID(),requestId).id();
    }

    private UUID contact(Principal user,UUID tenant,ConversionDraft input,Source source,UUID account,UUID requestId) {
        if (input.contactId()!=null) {
            var contact = customers.detail(user,tenant,CONTACT,ContactView.class,input.contactId());
            if (contact.archivedAt()!=null || !account.equals(contact.accountId())) throw conflict();
            return contact.id();
        }
        var draft = new ContactDraft(source.name(),source.email(),source.phone(),account,source.provenance(),false,
            input.contactCustomFields());
        return customers.create(user,tenant,CONTACT,false,draft::profile,draft.customFields(),UUID.randomUUID(),requestId).id();
    }

    private static String validate(ConversionDraft input) {
        if (input.version()==null || input.version()<1 || input.pipelineId()==null || input.dealTitle()==null ||
            input.dealTitle().isBlank() || input.dealTitle().strip().length()>160 ||
            input.dealTitle().codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.SURROGATE)) {
            throw invalid();
        }
        if (input.contactId()!=null && input.accountId()==null) throw invalid();
        if (input.accountId()!=null && input.accountCustomFields()!=null && !input.accountCustomFields().isEmpty()) throw invalid();
        if (input.contactId()!=null && input.contactCustomFields()!=null && !input.contactCustomFields().isEmpty()) throw invalid();
        return input.dealTitle().strip();
    }

    private static byte[] fingerprint(UUID lead,ConversionDraft input,String title) {
        String material = String.join("\u0000",lead.toString(),input.version().toString(),input.pipelineId().toString(),title,
            String.valueOf(input.accountId()),String.valueOf(input.contactId()),
            FieldService.fingerprintSuffix(input.accountCustomFields()),FieldService.fingerprintSuffix(input.contactCustomFields()));
        // Preserve receipts created before deals supported custom fields.
        String dealFields = FieldService.fingerprintSuffix(input.dealCustomFields());
        if (!dealFields.isEmpty()) material += "\u0000deal"+dealFields;
        try {
            return MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
