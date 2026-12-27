package ai.athenz.crm.leads;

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
class LeadService {
    record LeadCreated(UUID id) {}
    record LeadView(UUID id, String name, String company, String email, String phone, String domain,
                    String source, String channel, String provenance, String permissionBasis, String verification,
                    OffsetDateTime createdAt, boolean merged, boolean possibleDuplicate) {}
    record MergeLead(UUID survivorId,String confirmation) {}
    record LeadMerged(UUID sourceId,UUID survivorId) {}
    record DuplicateCandidate(UUID id,String name,String company,String reason) {}
    private record CompanyCandidate(UUID id,String name,String company,String companyKey) {}
    private record MatchKeys(String emailKey,String phoneKey,String domainKey,String companyKey) {}
    private record Receipt(UUID id,byte[] fingerprint) {}

    private static final int PAGE_SIZE = 25;
    private static final int MATCH_LIMIT = 10;
    private static final String SELECT_LEADS = """
        select lead.id,lead.name,lead.company,lead.email,lead.phone,lead.domain,lead.source,lead.channel,
          lead.provenance,lead.permission_basis,lead.verification,lead.created_at,lead.merged_at is not null as merged,
          exists (select 1 from leads other where other.tenant_id=lead.tenant_id and other.id<>lead.id and other.merged_at is null
             and ((lead.email_key<>'' and other.email_key=lead.email_key)
               or (lead.phone_key<>'' and other.phone_key=lead.phone_key)
               or (lead.domain_key<>'' and other.domain_key=lead.domain_key)
               or (lead.company_key<>'' and other.company_key=lead.company_key))) as possible_duplicate
        from leads lead where lead.tenant_id=:tenant
        """;

    private final JdbcClient db;
    private final WorkspaceService workspaces;

    LeadService(JdbcClient db,WorkspaceService workspaces) {
        this.db = db;
        this.workspaces = workspaces;
    }

    private void authorize(Principal user,UUID tenant,boolean write) {
        if (!workspaces.scopeWorkspace(user,tenant,write).canAccessLeads()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    public LeadCreated create(Principal user,UUID tenant,LeadDraft request,UUID key,UUID requestId) {
        authorize(user,tenant,true);
        LeadDraft draft = request.cleaned();
        String email = draft.emailKey();
        String phone = draft.phoneKey();
        String domain = draft.domainKey();
        byte[] fingerprint = digest(draft.fingerprintInput());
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
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        UUID id = db.sql("""
            insert into leads(tenant_id,owner_id,created_by,request_key,fingerprint,name,company,company_key,
                              email,email_key,phone,phone_key,domain,domain_key,source,channel,provenance,permission_basis)
            values (:tenant,(select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE'),
                    actor_id(),:key,:fingerprint,:name,:company,:companyKey,:email,:emailKey,:phone,:phoneKey,
                    :domain,:domainKey,:source,:channel,:provenance,:permissionBasis)
            returning id
            """).param("tenant",tenant).param("key",key).param("fingerprint",fingerprint)
            .param("name",draft.name()).param("company",draft.company()).param("companyKey",draft.companyKey())
            .param("email",draft.email()).param("emailKey",email).param("phone",draft.phone()).param("phoneKey",phone)
            .param("domain",draft.domain()).param("domainKey",domain).param("source",draft.source())
            .param("channel",draft.channel()).param("provenance",draft.provenance())
            .param("permissionBasis",draft.permissionBasis()).query(UUID.class).single();
        return new LeadCreated(id);
    }

    public List<LeadView> list(Principal user,UUID tenant,UUID after) {
        authorize(user,tenant,false);
        String bound = after == null ? "" : """
             and (lead.created_at,lead.id) < (
               select created_at,id from leads where tenant_id=:tenant and id=:after
             )
            """;
        if (after != null) {
            db.sql("select 1 from leads where tenant_id=:tenant and id=:after")
                .param("tenant",tenant).param("after",after).query(Integer.class).optional().orElseThrow(LeadService::missing);
        }
        var query = db.sql(SELECT_LEADS + " and lead.merged_at is null " + bound + " order by lead.created_at desc,lead.id desc limit :size")
            .param("tenant",tenant).param("size",PAGE_SIZE);
        if (after != null) query.param("after",after);
        return query.query(LeadView.class).list();
    }

    public LeadView detail(Principal user,UUID tenant,UUID lead) {
        authorize(user,tenant,false);
        return db.sql(SELECT_LEADS + " and lead.id=:lead")
            .param("tenant",tenant).param("lead",lead).query(LeadView.class).optional().orElseThrow(LeadService::missing);
    }

    public List<DuplicateCandidate> candidates(Principal user,UUID tenant,UUID lead) {
        authorize(user,tenant,false);
        MatchKeys keys = db.sql("""
            select email_key,phone_key,domain_key,company_key from leads where tenant_id=:tenant and id=:lead and merged_at is null
            """).param("tenant",tenant).param("lead",lead).query(MatchKeys.class).optional().orElseThrow(LeadService::missing);
        var exact = db.sql("""
            select id,name,company,case
              when email_key<>'' and email_key=:email then 'SAME_EMAIL'
              when phone_key<>'' and phone_key=:phone then 'SAME_PHONE'
              when domain_key<>'' and domain_key=:domain then 'SAME_DOMAIN'
              else 'SAME_COMPANY'
            end as reason
            from leads where tenant_id=:tenant and id<>:lead and merged_at is null and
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
              and char_length(company_key)>=6 and left(company_key,3)=left(:company,3)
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
