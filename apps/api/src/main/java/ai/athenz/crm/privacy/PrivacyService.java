package ai.athenz.crm.privacy;

import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.zip.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Customer export, erasure of a person, retention and closing a workspace. */
@Service
class PrivacyService {
    record EraseRequest(String confirmation) {}
    record RetentionRequest(Long version,Integer months) {}
    record ClosureRequest(Long version,String confirmation) {}
    record WorkspaceUse(long records,long recordLimit,long members,long memberLimit) {}
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(PrivacyService.class);
    // Internal keys and request data are left out. Everything else in these tables is the customer's.
    private static final String INTERNAL="tenant_id,request_key,fingerprint,email_key,phone_key,domain_key,company_key,company_prefix,request_id";
    private static final List<String> TABLES=List.of("members","leads","accounts","contacts","lead_conversions","lead_merges","deals","deal_stage_history",
        "pipelines","pipeline_stages","activities","tasks","custom_fields","custom_values","sales_teams","sales_team_members","record_shares","outreach_events","erasures");
    private static final String README="""
        This archive holds the records of one ATHENZ CRM workspace. Each .jsonl file has one JSON object per line.
        IDs link the files together. actor and created_by refer to the actor column in members.jsonl.

        Not included: AI drafts and uploaded import files, which are private to the person who made them, and mailbox credentials.
        audit.jsonl names changed fields and never their values.
        """;
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final TransactionTemplate tx;
    private final boolean worker;

    PrivacyService(JdbcClient db,WorkspaceService workspaces,TransactionTemplate tx,@Value("${crm.privacy.worker:true}") boolean worker) {
        this.db=db; this.workspaces=workspaces; this.tx=tx; this.worker=worker;
    }
    private static ResponseStatusException error(HttpStatus status) { return new ResponseStatusException(status); }

    @Transactional
    public void erase(Principal user,UUID tenant,String kind,UUID record,EraseRequest input,UUID requestId) {
        if(!workspaces.scopeWorkspace(user,tenant,true).managesTeam()) throw error(HttpStatus.FORBIDDEN);
        if(!Set.of("leads","contacts").contains(kind)||!db.sql("select field_record_visible(?,?,false)").param(kind).param(record).query(Boolean.class).single())
            throw error(HttpStatus.NOT_FOUND);
        if(!"ERASE".equals(input.confirmation())) throw error(HttpStatus.BAD_REQUEST);
        db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        if(!db.sql("select erase_person(?,?)").param(kind).param(record).query(Boolean.class).single()) throw error(HttpStatus.CONFLICT);
    }

    public Workspace retain(Principal user,UUID tenant,RetentionRequest input,UUID requestId) {
        if(input.version()==null||(input.months()!=null&&(input.months()<1||input.months()>120))) throw error(HttpStatus.BAD_REQUEST);
        return workspaces.retain(user,tenant,input.version(),input.months(),requestId);
    }
    public Workspace close(Principal user,UUID tenant,ClosureRequest input,boolean cancel,UUID requestId) {
        if(input.version()==null||(!cancel&&input.confirmation()==null)) throw error(HttpStatus.BAD_REQUEST);
        return workspaces.close(user,tenant,input.version(),cancel?null:input.confirmation(),requestId);
    }

    @Transactional
    public WorkspaceUse use(Principal user,UUID tenant) {
        if(!workspaces.scopeWorkspace(user,tenant,false).managesTeam()) throw error(HttpStatus.FORBIDDEN);
        return db.sql("""
            select coalesce((select records from workspace_usage where tenant_id=w.tenant_id),0) as records,w.record_limit,
              (select count(*) from members where tenant_id=w.tenant_id and status<>'REVOKED') as members,w.member_limit
            from workspaces w where w.tenant_id=?
            """).param(tenant).query(WorkspaceUse.class).single();
    }

    /** One consistent snapshot. Only an owner may take all of a workspace's data at once. */
    public byte[] export(Principal user,UUID tenant,UUID requestId) {
        var snapshot=new TransactionTemplate(Objects.requireNonNull(tx.getTransactionManager()));
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return snapshot.execute(status->{
            if(workspaces.scopeWorkspace(user,tenant,false)!=Role.OWNER) throw error(HttpStatus.FORBIDDEN);
            var bytes=new ByteArrayOutputStream();
            long total=0;
            try(var zip=new ZipOutputStream(bytes,StandardCharsets.UTF_8)) {
                entry(zip,"README.txt",README);
                entry(zip,"workspace.json",db.sql("select jsonb_build_object('id',tenant_id,'name',name,'time_zone',time_zone,'created_at',created_at,'exported_at',now()) from workspaces where tenant_id=?")
                    .param(tenant).query(String.class).single());
                for(String table:TABLES) {
                    zip.putNextEntry(new ZipEntry(table+".jsonl"));
                    try(var rows=db.sql("select (to_jsonb(t)-string_to_array(?,','))::text from "+table+" t where tenant_id=?").param(INTERNAL).param(tenant)
                            .withFetchSize(500).query(String.class).stream()) {
                        for(var row=rows.iterator();row.hasNext();total++) line(zip,row.next());
                    }
                    zip.closeEntry();
                }
                zip.putNextEntry(new ZipEntry("audit.jsonl"));
                // Batches meet at the same instant, because events can share one. IDs already written are skipped.
                OffsetDateTime before=null;
                var written=new HashSet<String>();
                for(int fresh=1;fresh>0;) {
                    var last=new OffsetDateTime[1];
                    int known=written.size();
                    db.sql("select to_jsonb(e)::text,at,id from sales_audit(null,cast(? as timestamptz),5000) e order by at desc limit 5000").param(before)
                        .query(rs->{
                            last[0]=rs.getObject(2,OffsetDateTime.class);
                            if(written.add(rs.getString(3))) line(zip,rs.getString(1));
                        });
                    fresh=written.size()-known;
                    before=last[0];
                }
                zip.closeEntry();
            } catch(IOException impossible) { throw new UncheckedIOException(impossible); }
            db.sql("insert into export_audit(tenant_id,actor,kind,state,columns,row_count,request_id) values (?,actor_id(),'workspace','ALL','{}',?,?)")
                .param(tenant).param(total).param(requestId).update();
            return bytes.toByteArray();
        });
    }
    private static void entry(ZipOutputStream zip,String name,String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
    private static void line(ZipOutputStream zip,String text) {
        try { zip.write(text.getBytes(StandardCharsets.UTF_8)); zip.write('\n'); }
        catch(IOException impossible) { throw new UncheckedIOException(impossible); }
    }

    @Scheduled(fixedDelay=600000,initialDelay=60000)
    void poll() {
        if(!worker) return;
        try { work(); }
        catch(RuntimeException unavailable) { LOG.warn("Privacy worker will retry type={}",unavailable.getClass().getSimpleName()); }
    }
    /** Each person and workspace commits separately, and one run is bounded. */
    int work() {
        int done=0;
        while(done<500&&Boolean.TRUE.equals(tx.execute(status->db.sql("select apply_retention()").query(Boolean.class).single()))) done++;
        while(done<510&&Boolean.TRUE.equals(tx.execute(status->db.sql("select close_due_workspace()").query(Boolean.class).single()))) done++;
        if(done>0) LOG.info("Privacy worker finished items={}",done);
        return done;
    }
}
