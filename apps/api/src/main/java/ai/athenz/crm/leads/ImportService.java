package ai.athenz.crm.leads;

import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.fields.FieldService.*;
import ai.athenz.crm.tenancy.Cursors;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.apache.commons.csv.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * CSV leads in three steps: upload, check without writing leads, then a background import. Each row becomes a lead in its
 * own transaction together with its row state, so a crash, cancellation or retry never creates the same row twice.
 */
@Service
class ImportService {
    static final int MAX_ROWS=10000,MAX_COLUMNS=50,MAX_CELL=2000;
    record ImportMapping(Long version,Map<String,Integer> columns,String source,String channel,String permissionBasis,String provenance) {}
    record ImportStart(Long version,Boolean skipDuplicates) {}
    record ImportView(UUID id,String fileName,List<String> headers,String status,int total,int valid,int invalid,int duplicates,int optedOut,
                      int imported,int rejected,String failure,OffsetDateTime createdAt,OffsetDateTime finishedAt,long version) {}
    record ImportRow(int rowNumber,String state,String field,String message,List<String> cells) {}
    private record Stored(int rowNumber,String[] cells) {}
    private record Claim(UUID tenantId,UUID id,String issuer,String subject,String email,UUID leaseToken) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private static final Set<String> PROFILE=Set.of("name","company","email","phone","domain","provenance");
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ImportService.class);

    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final LeadService leads;
    private final FieldService fields;
    private final Cursors cursors;
    private final TransactionTemplate tx;
    private final boolean worker;
    private final int leaseSeconds;
    private final ObjectMapper json=new ObjectMapper();

    ImportService(JdbcClient db,WorkspaceService workspaces,LeadService leads,FieldService fields,Cursors cursors,
                  TransactionTemplate tx,@Value("${crm.imports.worker:true}") boolean worker,@Value("${crm.imports.lease-seconds:60}") int leaseSeconds) {
        this.db=db; this.workspaces=workspaces; this.leads=leads; this.fields=fields; this.cursors=cursors;
        this.tx=tx; this.worker=worker; this.leaseSeconds=leaseSeconds;
    }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }

    private void authorize(Principal user,UUID tenant,boolean write) {
        if(!workspaces.scopeWorkspace(user,tenant,write).canAccessLeads()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    @Transactional
    public ImportView upload(Principal user,UUID tenant,byte[] file,String fileName,UUID key,UUID requestId) {
        authorize(user,tenant,false);
        String name=fileName==null?"":fileName.strip();
        if(name.isEmpty()||name.length()>120||name.codePoints().anyMatch(Character::isISOControl)) throw new InvalidLead("file","Use a file name up to 120 characters.");
        byte[] digest=digest(file,name);
        var prior=db.sql("select id,fingerprint from import_jobs where tenant_id=? and actor=actor_id() and request_key=?")
            .param(tenant).param(key).query(Receipt.class).optional();
        if(prior.isPresent()) {
            if(!MessageDigest.isEqual(prior.get().fingerprint(),digest)) throw conflict();
            return find(tenant,prior.get().id());
        }
        var table=parse(file);
        String[] headers=table.removeFirst();
        UUID id=db.sql("""
            insert into import_jobs(tenant_id,actor,request_key,request_id,fingerprint,file_name,headers,total)
            values (?,actor_id(),?,?,?,?,?,?) returning id
            """).param(tenant).param(key).param(requestId).param(digest).param(name).param(headers).param(table.size()).query(UUID.class).single();
        for(int from=0;from<table.size();from+=500) {
            // JSON keeps rows of different widths together in one statement.
            var part=new ArrayList<Map<String,Object>>();
            for(int i=from;i<Math.min(from+500,table.size());i++) part.add(Map.of("n",i+1,"c",table.get(i)));
            db.sql("""
                insert into import_rows(tenant_id,job_id,row_number,cells)
                select ?,?,(r->>'n')::int,array(select jsonb_array_elements_text(r->'c')) from jsonb_array_elements(?::jsonb) r
                """).param(tenant).param(id).param(json.writeValueAsString(part)).update();
        }
        return find(tenant,id);
    }

    static List<String[]> parse(byte[] file) {
        if(file==null||file.length==0) throw new InvalidLead("file","The file is empty.");
        String text;
        try {
            text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(file)).toString();
        } catch(CharacterCodingException wrong) {
            throw new InvalidLead("file","Save the file as CSV UTF-8 and upload it again.");
        }
        if(text.startsWith("\ufeff")) text=text.substring(1);
        if(text.indexOf('\0')>=0) throw new InvalidLead("file","Save the file as CSV UTF-8 and upload it again.");
        String first=text.lines().findFirst().orElse("");
        char delimiter=',';
        for(char candidate:new char[]{';','\t'}) if(count(first,candidate)>count(first,delimiter)) delimiter=candidate;
        var rows=new ArrayList<String[]>();
        try(var parser=CSVParser.parse(new StringReader(text),CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreEmptyLines(true).get())) {
            for(var record:parser) {
                if(rows.size()>MAX_ROWS) throw new InvalidLead("file","Split the file. One import takes up to 10,000 rows.");
                var cells=new String[record.size()];
                for(int i=0;i<cells.length;i++) {
                    cells[i]=plain(record.get(i));
                    if(cells[i].length()>MAX_CELL) throw new InvalidLead("file","Row "+(rows.size()+1)+" has a value over 2,000 characters.");
                }
                if(cells.length>MAX_COLUMNS) throw new InvalidLead("file","Use up to 50 columns.");
                if(Arrays.stream(cells).anyMatch(cell->!cell.isEmpty())) rows.add(cells);
            }
        } catch(IOException|UncheckedIOException|IllegalArgumentException broken) {
            throw new InvalidLead("file","The file is not valid CSV near line "+(rows.size()+1)+". Check for an unclosed quote.");
        }
        if(rows.size()<2) throw new InvalidLead("file","Include a header row and at least one lead.");
        if(Arrays.stream(rows.getFirst()).anyMatch(String::isEmpty)) throw new InvalidLead("file","Every column needs a header.");
        return rows;
    }
    private static long count(String text,char wanted) { return text.chars().filter(c->c==wanted).count(); }
    /** Exports put an apostrophe before text a spreadsheet could run as a formula. Take it off again. */
    private static String plain(String cell) {
        String value=cell.strip();
        return value.length()>1&&value.charAt(0)=='\''&&"=+-@".indexOf(value.charAt(1))>=0?value.substring(1):value;
    }

    @Transactional
    public List<ImportView> list(Principal user,UUID tenant) {
        authorize(user,tenant,false);
        return views("tenant_id=? order by created_at desc limit 20",tenant);
    }
    @Transactional
    public ImportView detail(Principal user,UUID tenant,UUID id) {
        authorize(user,tenant,false);
        return find(tenant,id);
    }
    private ImportView find(UUID tenant,UUID id) {
        return views("tenant_id=? and id=?",tenant,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private List<ImportView> views(String where,Object... params) {
        return db.sql("select * from import_jobs where "+where).params(params).query((rs,n)->new ImportView(rs.getObject("id",UUID.class),rs.getString("file_name"),
            List.of((String[])rs.getArray("headers").getArray()),rs.getString("status"),rs.getInt("total"),rs.getInt("valid"),rs.getInt("invalid"),
            rs.getInt("duplicates"),rs.getInt("opted_out"),rs.getInt("imported"),rs.getInt("rejected"),rs.getString("failure"),
            rs.getObject("created_at",OffsetDateTime.class),rs.getObject("finished_at",OffsetDateTime.class),rs.getLong("version"))).list();
    }

    @Transactional
    public Cursors.Page<ImportRow> rows(Principal user,UUID tenant,UUID id,String state,String after,int limit) {
        authorize(user,tenant,false);
        find(tenant,id);
        if(limit<1||limit>100||!Set.of("INVALID","DUPLICATE","REJECTED","VALID","NEW").contains(state)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String scope=cursors.scope(user,tenant,"import",id,state);
        var mark=cursors.read(scope,after);
        var found=db.sql("""
            select row_number,state,field,message,cells from import_rows where tenant_id=? and job_id=? and state=? and row_number>?
            order by row_number limit ?
            """).param(tenant).param(id).param(state).param(mark==null?0:mark.at().toEpochSecond()).param(limit+1)
            .query((rs,n)->new ImportRow(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),
                rs.getArray(5)==null?List.of():List.of((String[])rs.getArray(5).getArray()))).list();
        return cursors.page(scope,found,limit,row->new Cursors.Mark(java.time.Instant.ofEpochSecond(row.rowNumber()).atOffset(java.time.ZoneOffset.UTC),id));
    }

    /** The dry run. It reports every problem and writes no lead. */
    @Transactional
    public ImportView check(Principal user,UUID tenant,UUID id,ImportMapping input) {
        authorize(user,tenant,false);
        var job=current(tenant,id,input.version(),Set.of("UPLOADED","CHECKED"));
        var definitions=fields.list(user,tenant,"leads");
        validate(input,job.headers().size(),definitions);
        record Result(int row,String state,String field,String message,String email,String phone) {}
        var results=new ArrayList<Result>();
        var emails=new HashSet<String>(); var phones=new HashSet<String>();
        for(var row:stored(tenant,id,"row_number>0",MAX_ROWS)) {
            try {
                var draft=draft(input,job.fileName(),row,definitions).cleaned();
                draft.companyKey(); draft.domainKey();
                String email=draft.emailKey(),phone=draft.phoneKey();
                if(!FieldService.accepts(definitions,draft.customFields())) throw new InvalidLead("customFields","A custom field is missing or has an unsupported value.");
                boolean repeated=(!email.isEmpty()&&!emails.add(email))|(!phone.isEmpty()&&!phones.add(phone));
                results.add(new Result(row.rowNumber,repeated?"DUPLICATE":"VALID",repeated?"file":"",repeated?"Repeats an earlier row in this file.":"",email,phone));
            } catch(InvalidLead wrong) {
                results.add(new Result(row.rowNumber,"INVALID",wrong.field,wrong.getMessage(),"",""));
            }
        }
        // Only records this person can see count as duplicates, so the check reveals nothing hidden.
        var known=new HashSet<>(db.sql("""
            select email_key from leads where tenant_id=:t and merged_at is null and archived_at is null and email_key<>'' and email_key=any(:e)
            union select phone_key from leads where tenant_id=:t and merged_at is null and archived_at is null and phone_key<>'' and phone_key=any(:p)
            union select email_key from contacts where tenant_id=:t and archived_at is null and email_key<>'' and email_key=any(:e)
            union select phone_key from contacts where tenant_id=:t and archived_at is null and phone_key<>'' and phone_key=any(:p)
            """).param("t",tenant).param("e",emails.toArray(String[]::new)).param("p",phones.toArray(String[]::new)).query(String.class).list());
        var refused=new HashSet<>(db.sql("select suppressed_addresses(?,?)").param(emails.toArray(String[]::new)).param(phones.toArray(String[]::new)).query(String.class).list());
        results.replaceAll(r->r.state.equals("VALID")&&(known.contains(r.email)||known.contains(r.phone))
            ?new Result(r.row,"DUPLICATE","existing","A visible lead or contact has this email or phone.",r.email,r.phone):r);
        db.sql("""
            update import_rows t set state=r.state,field=r.field,message=r.message
            from jsonb_to_recordset(?::jsonb) as r(row int,state text,field text,message text)
            where t.tenant_id=? and t.job_id=? and t.row_number=r.row
            """).param(json.writeValueAsString(results.stream().map(r->Map.of("row",r.row,"state",r.state,"field",r.field,"message",r.message)).toList()))
            .param(tenant).param(id).update();
        var counts=results.stream().collect(Collectors.groupingBy(Result::state,Collectors.counting()));
        long blocked=results.stream().filter(r->refused.contains(r.email)||refused.contains(r.phone)).count();
        changed(db.sql("""
            update import_jobs set status='CHECKED',mapping=?::jsonb,valid=?,invalid=?,duplicates=?,opted_out=?,version=version+1
            where tenant_id=? and id=? and version=?
            """).param(json.writeValueAsString(input)).param(counts.getOrDefault("VALID",0L)).param(counts.getOrDefault("INVALID",0L))
            .param(counts.getOrDefault("DUPLICATE",0L)).param(blocked).param(tenant).param(id).param(input.version()).update());
        return find(tenant,id);
    }

    @Transactional
    public ImportView start(Principal user,UUID tenant,UUID id,ImportStart input) {
        authorize(user,tenant,true);
        var job=current(tenant,id,input.version(),Set.of("CHECKED"));
        if(input.skipDuplicates()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.sql("update import_rows set state=? where tenant_id=? and job_id=? and state='DUPLICATE'")
            .param(input.skipDuplicates()?"SKIPPED":"VALID").param(tenant).param(id).update();
        if(job.valid()+(input.skipDuplicates()?0:job.duplicates())==0) throw conflict();
        return queue(tenant,id,input.version());
    }

    @Transactional
    public ImportView cancel(Principal user,UUID tenant,UUID id) {
        authorize(user,tenant,true);
        find(tenant,id);
        changed(db.sql("""
            update import_jobs set status='CANCELLED',finished_at=now(),lease_token=null,lease_until=null,version=version+1
            where tenant_id=? and id=? and status in ('UPLOADED','CHECKED','QUEUED','RUNNING')
            """).param(tenant).param(id).update());
        return find(tenant,id);
    }

    /** Continues with the rows that have not been imported yet. */
    @Transactional
    public ImportView retry(Principal user,UUID tenant,UUID id) {
        authorize(user,tenant,true);
        var job=find(tenant,id);
        if(!Set.of("FAILED","CANCELLED").contains(job.status())||db.sql("select count(*) from import_rows where tenant_id=? and job_id=? and state='VALID' and cells is not null")
            .param(tenant).param(id).query(Integer.class).single()==0) throw conflict();
        return queue(tenant,id,job.version());
    }
    private ImportView queue(UUID tenant,UUID id,long version) {
        changed(db.sql("""
            update import_jobs set status='QUEUED',attempts=0,failure='',finished_at=null,lease_token=null,lease_until=null,version=version+1
            where tenant_id=? and id=? and version=?
            """).param(tenant).param(id).param(version).update());
        return find(tenant,id);
    }
    private ImportView current(UUID tenant,UUID id,Long version,Set<String> allowed) {
        var job=find(tenant,id);
        if(version==null||version<1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(job.version()!=version||!allowed.contains(job.status())) throw conflict();
        return job;
    }
    private static void changed(int rows) { if(rows!=1) throw conflict(); }

    private static void validate(ImportMapping mapping,int width,List<FieldView> definitions) {
        var columns=mapping.columns();
        if(columns==null||columns.get("name")==null) throw new InvalidLead("name","Choose the column that holds the lead name.");
        var custom=definitions.stream().map(field->field.id().toString()).collect(Collectors.toSet());
        for(var entry:columns.entrySet())
            if(entry.getValue()==null||entry.getValue()<0||entry.getValue()>=width||!(PROFILE.contains(entry.getKey())||custom.contains(entry.getKey())))
                throw new InvalidLead("columns","Refresh the page and map the columns again.");
        // Check the shared choices once instead of failing every row.
        new LeadDraft("Check","","","","",mapping.source(),mapping.channel(),mapping.provenance(),mapping.permissionBasis()).cleaned();
        if(mapping.provenance().length()>300) throw new InvalidLead("provenance","Use up to 300 characters.");
    }
    private static LeadDraft draft(ImportMapping mapping,String file,Stored row,List<FieldView> definitions) {
        java.util.function.Function<String,String> cell=field->{
            Integer column=mapping.columns().get(field);
            return column==null||column>=row.cells.length?"":row.cells[column];
        };
        var values=new ArrayList<FieldValue>();
        for(var field:definitions) {
            String value=cell.apply(field.id().toString());
            if(!value.isEmpty()) values.add(new FieldValue(field.id(),field.version(),value));
        }
        String origin=mapping.provenance().strip()+(cell.apply("provenance").isEmpty()?"":" · "+cell.apply("provenance"));
        String source=" ("+file+", row "+row.rowNumber+")";
        if(origin.length()+source.length()>500) origin=origin.substring(0,500-source.length());
        return new LeadDraft(cell.apply("name"),cell.apply("company"),cell.apply("email"),cell.apply("phone"),cell.apply("domain"),
            mapping.source(),mapping.channel(),origin+source,mapping.permissionBasis(),false,values);
    }
    private List<Stored> stored(UUID tenant,UUID id,String filter,int limit) {
        return db.sql("select row_number,cells from import_rows where tenant_id=? and job_id=? and cells is not null and "+filter+" order by row_number limit ?")
            .param(tenant).param(id).param(limit).query((rs,n)->new Stored(rs.getInt(1),(String[])rs.getArray(2).getArray())).list();
    }

    @Scheduled(fixedDelay=1000)
    void poll() {
        if(!worker) return;
        try { work(); }
        catch(RuntimeException unavailable) { LOG.warn("Import worker will retry type={}",unavailable.getClass().getSimpleName()); }
    }

    private static final class Stopped extends RuntimeException {
        private static final long serialVersionUID=1L;
        final boolean denied;
        final String reason;
        Stopped(String reason) { super(null,null,false,false); this.denied=reason!=null; this.reason=reason; }
    }

    /** Works through one job. Returns false when none was waiting. */
    boolean work() {
        var claimed=tx.execute(status->db.sql("select * from claim_import(?)").param(leaseSeconds).query(Claim.class).optional());
        if(claimed==null||claimed.isEmpty()) return false;
        var job=claimed.get();
        var user=new Principal(job.issuer,job.subject,job.email);
        try {
            for(List<Stored> chunk;!(chunk=tx.execute(status->{ hold(job,user,0,0); return stored(job.tenantId,job.id,"state='VALID'",100); })).isEmpty();) {
                var setup=tx.execute(status->{
                    hold(job,user,0,0);
                    return Map.entry(json.readValue(db.sql("select mapping from import_jobs where tenant_id=? and id=?").param(job.tenantId).param(job.id).query(String.class).single(),ImportMapping.class),
                        fields.list(user,job.tenantId,"leads"));
                });
                String file=tx.execute(status->{ hold(job,user,0,0); return find(job.tenantId,job.id).fileName(); });
                for(var row:chunk) insert(job,user,setup.getKey(),setup.getValue(),file,row);
            }
            tx.executeWithoutResult(status->{
                hold(job,user,0,0);
                db.sql("update import_jobs set status='DONE',finished_at=now(),lease_token=null,lease_until=null,version=version+1 where tenant_id=? and id=? and lease_token=?")
                    .param(job.tenantId).param(job.id).param(job.leaseToken).update();
            });
        } catch(Stopped stopped) {
            if(stopped.denied) tx.executeWithoutResult(status->db.sql("select halt_import(?,?,?,?)").param(job.tenantId).param(job.id).param(job.leaseToken)
                .param(stopped.reason).query(Boolean.class).single());
        }
        return true;
    }

    private void insert(Claim job,Principal user,ImportMapping mapping,List<FieldView> definitions,String file,Stored row) {
        // The key is derived from the row, so even a lost row update could not create a second lead.
        UUID key=UUID.nameUUIDFromBytes((job.id+":"+row.rowNumber).getBytes(StandardCharsets.UTF_8));
        try {
            tx.executeWithoutResult(status->{
                hold(job,user,1,0);
                var created=leads.create(user,job.tenantId,draft(mapping,file,row,definitions),key,job.id);
                changed(db.sql("update import_rows set state='IMPORTED',lead_id=?,cells=null where tenant_id=? and job_id=? and row_number=? and state='VALID'")
                    .param(created.id()).param(job.tenantId).param(job.id).param(row.rowNumber).update());
            });
        } catch(org.springframework.dao.DataAccessException full) {
            if(full.getMostSpecificCause() instanceof java.sql.SQLException sql&&"54000".equals(sql.getSQLState())) throw new Stopped("LIMIT_REACHED");
            throw full;
        } catch(InvalidLead|ResponseStatusException wrong) {
            tx.executeWithoutResult(status->{
                hold(job,user,0,1);
                db.sql("update import_rows set state='REJECTED',field=?,message=? where tenant_id=? and job_id=? and row_number=? and state='VALID'")
                    .param(wrong instanceof InvalidLead lead?lead.field:"record").param(wrong instanceof InvalidLead?wrong.getMessage():"The fields changed after the check. Import this row again.")
                    .param(job.tenantId).param(job.id).param(row.rowNumber).update();
            });
        }
    }

    /** Restores the uploader's context, rechecks access and extends the lease. Fails once the job was cancelled or taken over. */
    private void hold(Claim job,Principal user,int imported,int rejected) {
        try { authorize(user,job.tenantId,true); }
        catch(ResponseStatusException denied) { throw new Stopped("ACCESS_LOST"); }
        if(db.sql("""
            update import_jobs set lease_until=now()+make_interval(secs=>?),imported=imported+?,rejected=rejected+?
            where tenant_id=? and id=? and status='RUNNING' and lease_token=?
            """).param(leaseSeconds).param(imported).param(rejected).param(job.tenantId).param(job.id).param(job.leaseToken).update()!=1) throw new Stopped(null);
    }

    private static byte[] digest(byte[] file,String name) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update(name.getBytes(StandardCharsets.UTF_8)); digest.update((byte)0);
            return digest.digest(file);
        } catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
