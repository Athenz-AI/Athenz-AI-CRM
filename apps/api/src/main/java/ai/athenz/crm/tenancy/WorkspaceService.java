package ai.athenz.crm.tenancy;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class WorkspaceService {
    public record Principal(String issuer, String subject, String email) {
        public static Principal from(OidcUser user) {
            if (user == null || !Boolean.TRUE.equals(user.getEmailVerified()) || user.getEmail() == null
                    || user.getEmail().isBlank() || user.getEmail().length()>254) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
            return new Principal(user.getIssuer().toString(),user.getSubject(),user.getEmail().toLowerCase(Locale.ROOT));
        }
    }
    public record Workspace(UUID id, String name, Role role, String timeZone, Integer retentionMonths, java.time.OffsetDateTime closesAt, long version) {}
    record WorkspaceSettings(Long version, String timeZone) {}
    record Member(UUID id, String email, Role role, String status) {}
    record Receipt(UUID memberId, byte[] fingerprint) {}

    private final JdbcClient db;
    private final Set<String> creators;
    WorkspaceService(JdbcClient db,@org.springframework.beans.factory.annotation.Value("${crm.workspace-creators:}") Set<String> creators) {
        this.db = db;
        this.creators = creators.stream().map(value -> value.strip().toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
    }

    /** Approved verified addresses only. A single * allows everyone and is meant for local development. */
    public boolean canCreate(Principal user) {
        return creators.contains("*") || creators.contains(user.email());
    }

    /** The current date where the workspace operates. */
    @Transactional(propagation = Propagation.MANDATORY)
    public java.time.LocalDate today(UUID tenant) {
        return db.sql("select (now() at time zone time_zone)::date from workspaces where tenant_id=?")
            .param(tenant).query(java.time.LocalDate.class).single();
    }

    public Workspace configure(Principal user, UUID tenant, WorkspaceSettings input, UUID request) {
        UUID actor = identify(user);
        lock(tenant);
        authorize(tenant,actor);
        if (input.version() == null || input.timeZone() == null || !java.time.ZoneId.getAvailableZoneIds().contains(input.timeZone())
                || !db.sql("select exists (select from pg_timezone_names where name=?)").param(input.timeZone()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        context("crm.request",request);
        if (db.sql("update workspaces set time_zone=?,version=version+1 where tenant_id=? and version=?")
                .param(input.timeZone()).param(tenant).param(input.version()).update() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return current(tenant,actor);
    }

    private Workspace current(UUID tenant, UUID actor) {
        return db.sql("select w.tenant_id as id,w.name,m.role,w.time_zone,w.retention_months,w.closes_at,w.version from workspaces w join members m using(tenant_id) where w.tenant_id=? and m.actor=? and m.status='ACTIVE'")
            .param(tenant).param(actor).query(Workspace.class).single();
    }

    private void context(String key, Object value) {
        db.sql("select set_config(?, ?, true)").param(key).param(value.toString()).query(String.class).single();
    }

    // Serialize infrequent membership mutations. Permission checks run AFTER the lock.
    private void lock(UUID id) {
        db.sql("select pg_advisory_xact_lock(hashtextextended(?,0))")
            .param(id.toString()).query((rs, n) -> true).single();
    }

    private UUID identify(Principal user) {
        context("crm.issuer", user.issuer());
        context("crm.subject", user.subject());
        context("crm.email", user.email());
        db.sql("insert into identities(issuer,subject) values (?,?) on conflict do nothing")
            .param(user.issuer()).param(user.subject()).update();
        UUID id = db.sql("select id from identities where issuer=? and subject=?")
            .param(user.issuer()).param(user.subject()).query(UUID.class).single();
        context("crm.actor", id);
        return id;
    }

    public List<Workspace> list(Principal user, UUID after, UUID focus) {
        if (after != null && focus != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        UUID actor = identify(user);
        return db.sql("""
            select w.tenant_id as id,w.name,m.role,w.time_zone,w.retention_months,w.closes_at,w.version from workspaces w join members m using(tenant_id)
            where m.actor=? and m.status='ACTIVE'
              and w.tenant_id >= ? and (? or w.tenant_id > ?)
            order by w.tenant_id limit 100
            """).param(actor).param(focus == null ? new UUID(0,0) : focus)
            .param(after == null).param(after == null ? new UUID(0,0) : after).query(Workspace.class).list();
    }

    private Role membership(UUID tenant, UUID actor) {
        return db.sql("select role from members where tenant_id=? and actor=? and status='ACTIVE'")
            .param(tenant).param(actor).query(Role.class).optional().orElseThrow(WorkspaceService::missing);
    }

    private Role authorize(UUID tenant, UUID actor) {
        Role role = membership(tenant,actor);
        if (!role.managesTeam()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        context("crm.tenant", tenant);
        return role;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Role scopeWorkspace(Principal user, UUID tenant, boolean write) {
        UUID actor = identify(user);
        Role role = membership(tenant,actor);
        if (write && role.canAccessLeads()) {
            lock(tenant);
            role = membership(tenant,actor);
        }
        context("crm.tenant",tenant);
        return role;
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private Role owner(Principal user, UUID tenant, UUID request) {
        UUID actor = identify(user);
        lock(tenant);
        Role role = authorize(tenant,actor);
        if (role != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        context("crm.request",request);
        return role;
    }

    /** Archived people are erased after this many months. Null turns automatic erasure off. */
    public Workspace retain(Principal user, UUID tenant, long version, Integer months, UUID request) {
        owner(user,tenant,request);
        if (db.sql("""
                update workspaces set retention_months=?,retention_actor=case when ?::int is null then null else actor_id() end,version=version+1
                where tenant_id=? and version=? and retention_months is distinct from ?::int
                """).param(months).param(months).param(tenant).param(version).param(months).update() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return current(tenant,identify(user));
    }

    /** Schedules permanent deletion in thirty days, or cancels it. */
    public Workspace close(Principal user, UUID tenant, long version, String confirmation, UUID request) {
        owner(user,tenant,request);
        if (confirmation != null && !confirmation.equals(db.sql("select name from workspaces where tenant_id=?").param(tenant).query(String.class).single())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (db.sql("""
                update workspaces set closes_at=case when ? then now()+interval '30 days' end,closed_by=case when ? then actor_id() end,version=version+1
                where tenant_id=? and version=? and (closes_at is null)=?
                """).param(confirmation!=null).param(confirmation!=null).param(tenant).param(version).param(confirmation!=null).update() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return current(tenant,identify(user));
    }

    public UUID create(Principal user, String name, UUID key, UUID request) {
        if (!canCreate(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        UUID actor = identify(user);
        lock(actor);
        var prior = db.sql("select tenant_id as id,name,'OWNER' as role,time_zone,retention_months,closes_at,version from workspaces where creator=? and creation_key=?")
            .param(actor).param(key).query(Workspace.class).optional();
        if (prior.isPresent()) {
            if (!prior.get().name().equals(name)) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return prior.get().id();
        }
        UUID tenant = UUID.randomUUID();
        context("crm.tenant", tenant);
        db.sql("insert into workspaces(tenant_id,name,creator,creation_key) values (?,?,?,?)")
            .param(tenant).param(name).param(actor).param(key).update();
        UUID owner = UUID.randomUUID();
        db.sql("insert into members(tenant_id,id,actor,email,role,status) values (?,?,?,?,'OWNER','ACTIVE')")
            .param(tenant).param(owner).param(actor).param(user.email()).update();
        audit(owner, "workspace.created", "{name,role,status}", request);
        return tenant;
    }

    public List<Member> members(Principal user, UUID tenant, String query, UUID after) {
        authorize(tenant, identify(user));
        return db.sql("""
            select id,email,role,case when status='INVITED' and expires_at<=now()
                   then 'EXPIRED' else status end as status from members
            where tenant_id=? and status <> 'REVOKED' and starts_with(email,?)
            and (? or id > ?) order by id limit 100
            """).param(tenant).param(query)
            .param(after == null).param(after == null ? new UUID(0,0) : after).query(Member.class).list();
    }

    public UUID invite(Principal user, UUID tenant, String email, Role role, UUID key, UUID request) {
        UUID actor = identify(user);
        lock(tenant);
        if (!authorize(tenant, actor).manages(role)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        byte[] digest = digest(email + "\n" + role.name());
        var prior = receipt("invite", key, digest);
        if (prior.isPresent()) return prior.get();
        UUID id = UUID.randomUUID();
        db.sql("""
            insert into members(tenant_id,id,email,role,status,expires_at)
            values (?,?,?,?,'INVITED',now()+interval '48 hours')
            """).param(tenant).param(id).param(email).param(role.name()).update();
        remember("invite", key, digest, id);
        audit(id, "member.invited", "{email,role,status}", request);
        return id;
    }

    private byte[] digest(String input) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Optional<UUID> receipt(String operation, UUID key, byte[] digest) {
        return db.sql("""
            select member_id,fingerprint from receipts
            where tenant_id=workspace_id() and actor=actor_id() and operation=? and request_key=?
            """).param(operation).param(key).query(Receipt.class).optional().map(r -> {
                if (!java.security.MessageDigest.isEqual(digest,r.fingerprint())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                return r.memberId();
            });
    }

    private void remember(String operation, UUID key, byte[] digest, UUID id) {
        db.sql("insert into receipts(tenant_id,actor,operation,request_key,fingerprint,member_id) values (workspace_id(),actor_id(),?,?,?,?)")
            .param(operation).param(key).param(digest).param(id).update();
    }

    public UUID accept(Principal user, UUID tenant, UUID key, UUID request) {
        UUID actor = identify(user);
        lock(tenant);
        context("crm.tenant", tenant);
        byte[] digest = digest(user.email());
        var prior = receipt("accept", key, digest);
        if (prior.isPresent()) {
            return db.sql("select id from members where tenant_id=? and id=? and actor=? and status='ACTIVE'")
                .param(tenant).param(prior.get()).param(actor).query(UUID.class).optional().orElseThrow(WorkspaceService::missing);
        }
        UUID id = db.sql("""
            update members set actor=?,status='ACTIVE',version=version+1
            where tenant_id=? and email=? and status='INVITED' and expires_at>clock_timestamp() returning id
            """).param(actor).param(tenant).param(user.email()).query(UUID.class).optional().orElseThrow(WorkspaceService::missing);
        remember("accept", key, digest, id);
        audit(id, "member.accepted", "{actor,status}", request);
        return id;
    }

    public void revoke(Principal user, UUID tenant, UUID member, UUID request) {
        UUID actor = identify(user);
        lock(tenant);
        Role caller = authorize(tenant, actor);
        Role target = db.sql("select role from members where tenant_id=? and id=? and status<>'REVOKED'")
            .param(tenant).param(member).query(Role.class).optional().orElseThrow(WorkspaceService::missing);
        if (!caller.manages(target)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        db.sql("update members set status='REVOKED',version=version+1 where tenant_id=? and id=?")
            .param(tenant).param(member).update();
        audit(member, "member.revoked", "{status}", request);
    }

    private void audit(UUID id, String operation, String fields, UUID request) {
        db.sql("""
            insert into audit_log(tenant_id,actor,operation,member_id,changed_fields,request_id)
            values (workspace_id(),actor_id(),?,?,?::text[],?)
            """).param(operation).param(id).param(fields).param(request).update();
    }
}
