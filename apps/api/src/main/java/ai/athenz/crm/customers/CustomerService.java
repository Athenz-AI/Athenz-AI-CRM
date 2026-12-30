package ai.athenz.crm.customers;

import ai.athenz.crm.fields.FieldService.FieldValue;
import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.leads.CompanyMatch;
import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static ai.athenz.crm.customers.CustomerData.*;

@Service
@Transactional
class CustomerService {
    enum State { ACTIVE, ARCHIVED, ALL }
    enum Ownership { ALL, UNASSIGNED }
    enum Kind {
        ACCOUNT("accounts","name,domain,industry,location,service_fit"),
        CONTACT("contacts","""
            name,email,phone,
            (select a.id from accounts a where a.tenant_id=contacts.tenant_id and a.id=contacts.account_id) as account_id,
            provenance,outreach_blocked('contacts',id) as opted_out
            """);

        final String table;
        final String selection;
        Kind(String table,String profileColumns) {
            this.table = table;
            selection = "select id,"+profileColumns+",owner_id,version,created_at,archived_at from "+table+" where tenant_id=:tenant";
        }
    }
    private record Receipt(UUID id,byte[] fingerprint) {}
    private final JdbcClient db;
    private final FieldService customFields;
    private final WorkspaceService workspaces;
    private final Cursors cursors;

    CustomerService(JdbcClient db,WorkspaceService workspaces,FieldService customFields,Cursors cursors) {
        this.customFields = customFields;
        this.db = db;
        this.cursors = cursors;
        this.workspaces = workspaces;
    }

    public CustomerCreated create(Principal actor,UUID tenant,Kind kind,Boolean unassigned,
                                  Supplier<Map<String,Object>> profile,List<FieldValue> values,UUID key,UUID requestId) {
        var role = workspaces.scopeWorkspace(actor,tenant,true);
        boolean leaveUnassigned = Boolean.TRUE.equals(unassigned);
        if (!role.canAccessLeads() || (leaveUnassigned && !role.canMergeLeads())) throw denied();
        Map<String,Object> fields = profile.get();
        byte[] fingerprint = fingerprint(fields,leaveUnassigned,values);
        var prior = db.sql("select id,fingerprint from "+kind.table+
                " where tenant_id=:tenant and created_by=actor_id() and request_key=:key")
            .param("tenant",tenant).param("key",key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!MessageDigest.isEqual(prior.get().fingerprint(),fingerprint)) throw conflict();
            return new CustomerCreated(prior.get().id());
        }
        verifyLink(tenant,(UUID)fields.get("account_id"),null);
        requestContext(requestId);
        String columns = String.join(",",fields.keySet());
        String parameters = fields.keySet().stream().map(field -> ":"+field).collect(Collectors.joining(","));
        UUID id = db.sql("insert into "+kind.table+"(tenant_id,owner_id,created_by,request_key,fingerprint,"+columns+
            ") values (:tenant,case when :unassigned then null else "+
            "(select id from members where tenant_id=:tenant and actor=actor_id() and status='ACTIVE') end,"+
            "actor_id(),:key,:fingerprint,"+parameters+") returning id")
            .params(fields).param("tenant",tenant).param("unassigned",leaveUnassigned)
            .param("key",key).param("fingerprint",fingerprint).query(UUID.class).single();
        customFields.save(tenant,kind.table,id,values);
        return new CustomerCreated(id);
    }

    public <T extends View> Cursors.Page<T> list(Principal actor,UUID tenant,Kind kind,Class<T> model,State state,
                                        Ownership ownership,int limit,String after) {
        authorize(actor,tenant,false);
        if (limit<1 || limit>100) throw new InvalidCustomer("limit","Enter a page size from 1 to 100.");
        String filter = switch (state) {
            case ACTIVE -> " and archived_at is null";
            case ARCHIVED -> " and archived_at is not null";
            case ALL -> "";
        };
        if (ownership == Ownership.UNASSIGNED) filter += " and owner_id is null";
        String scope = cursors.scope(actor,tenant,kind,state,ownership);
        var mark = cursors.read(scope,after);
        if (mark != null) filter += " and (created_at,id)<(:at,:after)";
        var statement = db.sql(kind.selection+filter+" order by created_at desc,id desc limit :limit")
            .param("tenant",tenant).param("limit",limit+1);
        if (mark != null) statement.param("at",mark.at()).param("after",mark.id());
        return cursors.page(scope,statement.query(model).list(),limit,row -> new Cursors.Mark(row.createdAt(),row.id()));
    }

    /** Possible duplicates of a contact among visible contacts and leads. Signals only, and nothing is changed. */
    public List<ContactCandidate> candidates(Principal actor,UUID tenant,UUID id) {
        ContactView contact = detail(actor,tenant,Kind.CONTACT,ContactView.class,id);
        if (contact.archivedAt()!=null) throw missing();
        var found = new java.util.ArrayList<>(db.sql("""
            with me as (select id,email_key,phone_key,account_id from contacts where tenant_id=:tenant and id=:id),
            company as (select lower(a.name) as key from accounts a join me on a.id=me.account_id where a.tenant_id=:tenant)
            select * from (
              select 'contacts' as kind,c.id,c.name,c.email as detail,
                case when me.email_key<>'' and c.email_key=me.email_key then 'SAME_EMAIL' else 'SAME_PHONE' end as reason,c.created_at
              from contacts c,me where c.tenant_id=:tenant and c.id<>me.id and c.archived_at is null
                and ((c.email_key<>'' and c.email_key=me.email_key) or (c.phone_key<>'' and c.phone_key=me.phone_key))
              union all
              select 'leads',l.id,l.name,coalesce(nullif(l.email,''),l.company),
                case when me.email_key<>'' and l.email_key=me.email_key then 'SAME_EMAIL'
                  when me.phone_key<>'' and l.phone_key=me.phone_key then 'SAME_PHONE' else 'SAME_COMPANY' end,l.created_at
              from leads l,me where l.tenant_id=:tenant and l.archived_at is null and l.merged_at is null
                and ((l.email_key<>'' and l.email_key=me.email_key) or (l.phone_key<>'' and l.phone_key=me.phone_key)
                  or (l.company_key<>'' and l.company_key=(select key from company)))
                and not exists (select from lead_conversions r where r.tenant_id=l.tenant_id and r.lead_id=l.id and r.contact_id=me.id)
            ) matches order by case reason when 'SAME_EMAIL' then 0 when 'SAME_PHONE' then 1 else 2 end,created_at desc,id limit 10
            """).param("tenant",tenant).param("id",id).query(ContactCandidate.class).list());
        if (contact.accountId()!=null && found.size()<10) {
            var seen = found.stream().map(ContactCandidate::id).collect(Collectors.toSet());
            String name = contact.name().toLowerCase(java.util.Locale.ROOT);
            db.sql("""
                select 'contacts' as kind,id,name,email as detail,'SIMILAR_NAME' as reason from contacts
                where tenant_id=? and account_id=? and id<>? and archived_at is null order by created_at desc,id limit 200
                """).param(tenant).param(contact.accountId()).param(id).query(ContactCandidate.class).list().stream()
                .filter(other -> !seen.contains(other.id()))
                .filter(other -> other.name().equalsIgnoreCase(contact.name()) || CompanyMatch.nearby(name,other.name().toLowerCase(java.util.Locale.ROOT)))
                .limit(10-found.size()).forEach(found::add);
        }
        return found;
    }

    public <T extends View> T detail(Principal actor,UUID tenant,Kind kind,Class<T> model,UUID id) {
        authorize(actor,tenant,false);
        return find(tenant,kind,model,id);
    }

    public <T extends View> T edit(Principal actor,UUID tenant,Kind kind,Class<T> model,UUID id,Long version,
                                   Supplier<Map<String,Object>> profile,List<FieldValue> values,UUID requestId) {
        authorize(actor,tenant,true);
        T existing = mutable(tenant,kind,model,id,version);
        Map<String,Object> fields = profile.get();
        if (kind==Kind.CONTACT) {
            UUID requested = (UUID)fields.get("account_id");
            verifyLink(tenant,requested,existing.accountId());
            // The RLS-filtered view represents both absent and inaccessible links as null.
            if (existing.accountId()==null) {
                if (requested==null) {
                    fields.remove("account_id");
                } else if (db.sql("select account_id is not null from contacts where tenant_id=:tenant and id=:id")
                        .param("tenant",tenant).param("id",id).query(Boolean.class).single()) {
                    throw denied();
                }
            }
        }
        requestContext(requestId);
        String assignments = fields.keySet().stream().map(field -> field+"=:"+field).collect(Collectors.joining(","));
        change(tenant,kind,id,version,assignments,fields);
        customFields.save(tenant,kind.table,id,values);
        return find(tenant,kind,model,id);
    }

    public <T extends View> T archive(Principal actor,UUID tenant,Kind kind,Class<T> model,UUID id,Long version,UUID requestId) {
        authorize(actor,tenant,true);
        mutable(tenant,kind,model,id,version);
        requestContext(requestId);
        change(tenant,kind,id,version,"archived_at=clock_timestamp()",Map.of());
        return find(tenant,kind,model,id);
    }

    private void change(UUID tenant,Kind kind,UUID id,long version,String assignments,Map<String,Object> fields) {
        int changed = db.sql("update "+kind.table+" set "+assignments+",version=version+1 "+
                "where tenant_id=:tenant and id=:id and version=:version and archived_at is null")
            .params(fields).param("tenant",tenant).param("id",id).param("version",version).update();
        if (changed != 1) throw conflict();
    }

    private <T extends View> T mutable(UUID tenant,Kind kind,Class<T> model,UUID id,Long version) {
        T existing = find(tenant,kind,model,id);
        if (version==null || version<1) throw new InvalidCustomer("version","A positive record version is required.");
        if (existing.version()!=version || existing.archivedAt()!=null) throw conflict();
        return existing;
    }

    private <T extends View> T find(UUID tenant,Kind kind,Class<T> model,UUID id) {
        return db.sql(kind.selection+" and id=:id").param("tenant",tenant).param("id",id)
            .query(model).optional().orElseThrow(CustomerService::missing);
    }

    private void verifyLink(UUID tenant,UUID newAccount,UUID existingAccount) {
        if (newAccount==null || Objects.equals(newAccount,existingAccount)) return;
        boolean available = db.sql("select archived_at is null from accounts where tenant_id=:tenant and id=:id for share")
            .param("tenant",tenant).param("id",newAccount).query(Boolean.class).optional().orElseThrow(CustomerService::missing);
        if (!available) throw conflict();
    }

    private void authorize(Principal actor,UUID tenant,boolean write) {
        if (!workspaces.scopeWorkspace(actor,tenant,write).canAccessLeads()) throw denied();
    }

    private void requestContext(UUID requestId) {
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
    }

    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }

    private static byte[] fingerprint(Map<String,Object> fields,boolean unassigned,List<FieldValue> values) {
        var material = new StringJoiner("\u0000").add(Boolean.toString(unassigned));
        fields.values().forEach(value -> material.add(String.valueOf(value)));
        try {
            return MessageDigest.getInstance("SHA-256").digest((material.toString()+FieldService.fingerprintSuffix(values)).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
