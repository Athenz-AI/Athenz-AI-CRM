package ai.athenz.crm.leads;

import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.fields.FieldService.FieldValue;
import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class LeadService {
    record LeadCreated(UUID id) {}
    public record LeadView(UUID id, String name, String company, String email, String phone, String domain,
                    String source, String channel, String provenance, String permissionBasis, String verification,
                    OffsetDateTime createdAt, boolean merged, boolean possibleDuplicate,
                    long version, UUID ownerId, OffsetDateTime archivedAt, boolean converted, boolean optedOut) {}
    record LeadEdit(Long version,String name,String company,String email,String phone,String domain,List<FieldValue> customFields) {}
    record LeadArchive(Long version) {}
    record LeadPermission(Long version,String permissionBasis,String evidence) {}
    enum State { ACTIVE, ARCHIVED, ALL }
    enum Ownership { ALL, UNASSIGNED }
    record MergeLead(UUID survivorId,String confirmation) {}
    record LeadMerged(UUID sourceId,UUID survivorId) {}
    record DuplicateCandidate(UUID id,String name,String company,String reason) {}
    private record CompanyCandidate(UUID id,String name,String company,String companyKey) {}
    private record MatchKeys(String emailKey,String phoneKey,String domainKey,String companyKey) {}
    private record Receipt(UUID id,byte[] fingerprint) {}

    private static final int MATCH_LIMIT = 10;
    private static final String SELECT_LEADS = """
        select lead.id,lead.name,lead.company,lead.email,lead.phone,lead.domain,lead.source,lead.channel,
          lead.provenance,lead.permission_basis,lead.verification,lead.created_at,lead.merged_at is not null as merged,
          lead.version,lead.owner_id,lead.archived_at,outreach_blocked('leads',lead.id) as opted_out,
          exists (select from lead_conversions c where c.tenant_id=lead.tenant_id and c.lead_id=lead.id) as converted,
          (:duplicates) as possible_duplicate
        from leads lead where lead.tenant_id=:tenant
        """.replace(":duplicates",java.util.stream.Stream.of("email_key","phone_key","domain_key","company_key")
            .map(LeadService::sameKey).collect(java.util.stream.Collectors.joining(" or ")));

    // One check per key. A single check with OR cannot use the partial indexes and scans the workspace for every row.
    private static String sameKey(String key) {
        return """
            exists (select from leads other where other.tenant_id=lead.tenant_id and other.id<>lead.id
              and other.merged_at is null and other.archived_at is null
              and lead.KEY<>'' and other.KEY<>'' and other.KEY=lead.KEY)
            """.replace("KEY",key);
    }

    private final JdbcClient db;
    private final FieldService customFields;
    private final WorkspaceService workspaces;

    LeadService(JdbcClient db,WorkspaceService workspaces,FieldService customFields) {
        this.customFields = customFields;
        this.db = db;
        this.workspaces = workspaces;
    }

    private Role authorize(Principal user,UUID tenant,boolean write) {
        Role role = workspaces.scopeWorkspace(user,tenant,write);
        if (!role.canAccessLeads()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return role;
    }

    public LeadCreated create(Principal user,UUID tenant,LeadDraft request,UUID key,UUID requestId) {
        Role role = authorize(user,tenant,true);
        LeadDraft draft = request.cleaned();
        boolean unassigned = Boolean.TRUE.equals(draft.unassigned());
        if (unassigned && !role.canMergeLeads()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        String email = draft.emailKey();
        String phone = draft.phoneKey();
        String domain = draft.domainKey();
        byte[] fingerprint = digest(draft.fingerprintInput()+FieldService.fingerprintSuffix(draft.customFields()));
        var prior = db.sql("""
            select id,fingerprint from leads
            where tenant_id=:tenant and created_by=actor_id() and request_key=:key
            """).param("tenant",tenant).param("key",key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!Arrays.equals(fingerprint,prior.get().fingerprint())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            return new LeadCreated(prior.get().id());
        }
        auditContext(requestId);
        UUID id = db.sql("""
            insert into leads(tenant_id,owner_id,created_by,request_key,fingerprint,name,company,company_key,
                              email,email_key,phone,phone_key,domain,domain_key,source,channel,provenance,permission_basis)
            values (:tenant,(select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE' and not :unassigned),
                    actor_id(),:key,:fingerprint,:name,:company,:companyKey,:email,:emailKey,:phone,:phoneKey,
                    :domain,:domainKey,:source,:channel,:provenance,:permissionBasis)
            returning id
            """).param("tenant",tenant).param("key",key).param("fingerprint",fingerprint).param("unassigned",unassigned)
            .param("name",draft.name()).param("company",draft.company()).param("companyKey",draft.companyKey())
            .param("email",draft.email()).param("emailKey",email).param("phone",draft.phone()).param("phoneKey",phone)
            .param("domain",draft.domain()).param("domainKey",domain).param("source",draft.source())
            .param("channel",draft.channel()).param("provenance",draft.provenance())
            .param("permissionBasis",draft.permissionBasis()).query(UUID.class).single();
        customFields.save(tenant,"leads",id,draft.customFields());
        return new LeadCreated(id);
    }

    public List<LeadView> list(Principal user,UUID tenant,UUID after,State state,Ownership ownership,int limit) {
        authorize(user,tenant,false);
        if (limit<1 || limit>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String filter = " and lead.merged_at is null" + switch (state) {
            case ACTIVE -> " and lead.archived_at is null";
            case ARCHIVED -> " and lead.archived_at is not null";
            case ALL -> "";
        };
        if (ownership==Ownership.UNASSIGNED) filter += " and lead.owner_id is null";
        String bound = after == null ? "" : ("""
             and (lead.created_at,lead.id) < (
               select created_at,id from leads lead where lead.tenant_id=:tenant and lead.id=:after %s
             )
            """).formatted(filter);
        if (after != null) {
            db.sql("select 1 from leads lead where lead.tenant_id=:tenant and lead.id=:after" + filter)
                .param("tenant",tenant).param("after",after).query(Integer.class).optional().orElseThrow(LeadService::missing);
        }
        var query = db.sql(SELECT_LEADS + filter + bound + " order by lead.created_at desc,lead.id desc limit :size")
            .param("tenant",tenant).param("size",limit);
        if (after != null) query.param("after",after);
        return query.query(LeadView.class).list();
    }

    public LeadView detail(Principal user,UUID tenant,UUID lead) {
        authorize(user,tenant,false);
        return visibleLead(tenant,lead);
    }

    private LeadView visibleLead(UUID tenant,UUID lead) {
        return db.sql(SELECT_LEADS + " and lead.id=:lead")
            .param("tenant",tenant).param("lead",lead).query(LeadView.class).optional().orElseThrow(LeadService::missing);
    }

    public LeadView edit(Principal user,UUID tenant,UUID lead,LeadEdit input,UUID requestId) {
        authorize(user,tenant,true);
        checkVersion(tenant,lead,input.version());
        if (input.company()==null || input.email()==null || input.phone()==null || input.domain()==null) {
            throw new InvalidLead("profile","Send all profile fields. Use empty text to clear an optional value.");
        }
        LeadDraft draft = new LeadDraft(input.name(),input.company(),input.email(),input.phone(),input.domain(),
            null,null,null,null).cleanedIdentity();
        auditContext(requestId);
        int changed = db.sql("""
            update leads set name=:name,company=:company,company_key=:companyKey,email=:email,email_key=:emailKey,
              phone=:phone,phone_key=:phoneKey,domain=:domain,domain_key=:domainKey,version=version+1
            where tenant_id=:tenant and id=:lead and version=:version and archived_at is null and merged_at is null
            """).param("tenant",tenant).param("lead",lead).param("version",input.version())
            .param("name",draft.name()).param("company",draft.company()).param("companyKey",draft.companyKey())
            .param("email",draft.email()).param("emailKey",draft.emailKey()).param("phone",draft.phone())
            .param("phoneKey",draft.phoneKey()).param("domain",draft.domain()).param("domainKey",draft.domainKey()).update();
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        customFields.save(tenant,"leads",lead,input.customFields());
        return visibleLead(tenant,lead);
    }

    public LeadView archive(Principal user,UUID tenant,UUID lead,LeadArchive input,UUID requestId) {
        authorize(user,tenant,true);
        checkVersion(tenant,lead,input.version());
        auditContext(requestId);
        int changed = db.sql("""
            update leads set archived_at=clock_timestamp(),version=version+1
            where tenant_id=:tenant and id=:lead and version=:version and archived_at is null and merged_at is null
            """).param("tenant",tenant).param("lead",lead).param("version",input.version()).update();
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return visibleLead(tenant,lead);
    }

    /** Records a new permission basis with its evidence. An active opt-out stays in force. */
    public LeadView changePermission(Principal user,UUID tenant,UUID lead,LeadPermission input,UUID requestId) {
        authorize(user,tenant,true);
        checkVersion(tenant,lead,input.version());
        String basis = LeadDraft.permission(input.permissionBasis());
        String evidence = LeadDraft.evidence(input.evidence());
        auditContext(requestId);
        db.sql("select set_config('crm.evidence',?,true)").param(evidence).query(String.class).single();
        int changed = db.sql("""
            update leads set permission_basis=:basis,version=version+1
            where tenant_id=:tenant and id=:lead and version=:version and archived_at is null and merged_at is null
              and permission_basis<>:basis
            """).param("tenant",tenant).param("lead",lead).param("version",input.version()).param("basis",basis).update();
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return visibleLead(tenant,lead);
    }

    private void checkVersion(UUID tenant,UUID lead,Long version) {
        LeadView record = visibleLead(tenant,lead);
        if (version==null || version<1) throw new InvalidLead("version","A positive record version is required.");
        if (record.version()!=version || record.merged() || record.archivedAt()!=null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    private void auditContext(UUID requestId) {
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
    }

    public List<DuplicateCandidate> candidates(Principal user,UUID tenant,UUID lead) {
        authorize(user,tenant,false);
        MatchKeys keys = db.sql("""
            select email_key,phone_key,domain_key,company_key from leads
            where tenant_id=:tenant and id=:lead and merged_at is null and archived_at is null
            """).param("tenant",tenant).param("lead",lead).query(MatchKeys.class).optional().orElseThrow(LeadService::missing);
        var exact = db.sql("""
            select id,name,company,case
              when email_key<>'' and email_key=:email then 'SAME_EMAIL'
              when phone_key<>'' and phone_key=:phone then 'SAME_PHONE'
              when domain_key<>'' and domain_key=:domain then 'SAME_DOMAIN'
              else 'SAME_COMPANY'
            end as reason
            from leads where tenant_id=:tenant and id<>:lead and merged_at is null and archived_at is null and
              ((email_key<>'' and email_key=:email) or (phone_key<>'' and phone_key=:phone)
              or (domain_key<>'' and domain_key=:domain) or (company_key<>'' and company_key=:company))
            order by created_at desc,id desc limit :limit
            """).param("tenant",tenant).param("lead",lead)
            .param("email",keys.emailKey()).param("phone",keys.phoneKey())
            .param("domain",keys.domainKey()).param("company",keys.companyKey())
            .param("limit",MATCH_LIMIT).query(DuplicateCandidate.class).list();
        if (exact.size()==MATCH_LIMIT || keys.companyKey().codePointCount(0,keys.companyKey().length())<6) return exact;
        var exactIds = exact.stream().map(DuplicateCandidate::id).collect(java.util.stream.Collectors.toSet());
        var nearby = db.sql("""
            select id,name,company,company_key from leads where tenant_id=:tenant and id<>:lead
              and merged_at is null and archived_at is null
              and company_prefix<>'' and company_prefix=left(:company,3)
              and company_key<>:company order by created_at desc,id desc limit 50
            """).param("tenant",tenant).param("lead",lead).param("company",keys.companyKey())
            .query(CompanyCandidate.class).list();
        var results = new ArrayList<>(exact);
        nearby.stream().filter(candidate -> !exactIds.contains(candidate.id()))
            .filter(candidate -> CompanyMatch.nearby(keys.companyKey(),candidate.companyKey()))
            .limit(MATCH_LIMIT-exact.size())
            .map(candidate -> new DuplicateCandidate(candidate.id(),candidate.name(),candidate.company(),"SIMILAR_COMPANY"))
            .forEach(results::add);
        return results;
    }

    public LeadMerged merge(Principal user,UUID tenant,UUID source,MergeLead draft,UUID key,UUID requestId) {
        if (!workspaces.scopeWorkspace(user,tenant,true).canMergeLeads()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        UUID survivor = draft.survivorId();
        if (!"MERGE".equals(draft.confirmation()) || survivor==null || source.equals(survivor)) {
            throw new InvalidLead("survivorId","Select a different lead to keep and confirm the merge.");
        }

        var previous = db.sql("""
            select source_id,survivor_id from lead_merges
            where tenant_id=:tenant and actor=actor_id() and request_key=:key
            """).param("tenant",tenant).param("key",key).query(LeadMerged.class).optional();
        LeadMerged result = new LeadMerged(source,survivor);
        if (previous.isPresent()) {
            if (!previous.get().equals(result)) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return previous.get();
        }
        int visible = db.sql("select count(*) from leads where tenant_id=:tenant and id in (:source,:survivor)")
            .param("tenant",tenant).param("source",source).param("survivor",survivor).query(Integer.class).single();
        if (visible!=2) throw missing();

        db.sql("""
            insert into lead_merges(tenant_id,source_id,survivor_id,actor,request_key,request_id)
            values (:tenant,:source,:survivor,actor_id(),:key,:requestId)
            """).param("tenant",tenant).param("source",source).param("survivor",survivor)
            .param("key",key).param("requestId",requestId).update();
        return result;
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static byte[] digest(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
