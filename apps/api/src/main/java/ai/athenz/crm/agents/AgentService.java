package ai.athenz.crm.agents;

import ai.athenz.crm.tenancy.Features;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import ai.athenz.crm.leads.LeadService;
import ai.athenz.crm.deals.DealService;
import ai.athenz.crm.fields.FieldService;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableScheduling
public class AgentService {
    enum Mode {
        ENQUIRY("Identify discovery gaps and ask three specific questions for the project."),
        EMAIL("Write only a concise follow-up email body with ATHENZ Studio signature. The subject is supplied separately. Ask one useful question and offer an opt-out."),
        VOICE("Write a short spoken follow-up. Identify yourself as an automated ATHENZ Studio assistant. Ask permission to continue. No stage directions."),
        PROPOSAL("Prepare suggested scope, deliverables, assumptions, exclusions and acceptance checks. No prices or promises."),
        PROJECT("Recommend the next milestone actions, possible blockers and owner questions. Flag any schedule conflict."),
        HANDOVER("Write a practical handover checklist including testing, secure transfer, sign-off and support.");
        final String task;
        Mode(String task) { this.task=task; }
        boolean lead() { return this==ENQUIRY || this==EMAIL || this==VOICE; }
    }
    record Scope(Principal user,UUID tenant,UUID record,Mode mode) {}
    record AgentRequest(Mode mode,Long version,Integer delayMinutes) {}
    record AgentReview(Mode mode,String decision,String draft) {}
    record AgentRun(UUID id,String status,String draft,String revision,long version,OffsetDateTime dueAt,
                    OffsetDateTime createdAt,String model,int tokens,String failure) {}
    record AgentActivity(UUID id,UUID record,String title,String mode,String status,OffsetDateTime dueAt,long version) {}
    private record Claim(UUID tenantId,UUID id,String mode,UUID recordId,String issuer,String subject,String email,UUID leaseToken) {}
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(AgentService.class);
    private static final String SELECT="""
        select id,status,draft,revision,record_version as version,due_at,created_at,model,tokens,failure
          from agent_runs where tenant_id=workspace_id() and actor=actor_id()
          and coalesce(lead_id,deal_id)=? and mode=?
        """;
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    private final LeadService leads;
    private final DealService deals;
    private final FieldService fields;
    private final TransactionTemplate tx;
    private final LocalModel model;
    private final Features features;
    private final boolean enabled;
    private final boolean worker;
    private final int leaseSeconds;
    private final int backoffSeconds;

    AgentService(JdbcClient db,WorkspaceService workspaces,LeadService leads,DealService deals,FieldService fields,
                 TransactionTemplate tx,LocalModel model,Features features,
                 @Value("${crm.agents.worker:true}") boolean worker,
                 // Longer than the model's two-minute request timeout, so a healthy worker keeps its lease.
                 @Value("${crm.agents.lease-seconds:180}") int leaseSeconds,
                 @Value("${crm.agents.backoff-seconds:30}") int backoffSeconds) {
        this.db=db; this.workspaces=workspaces; this.leads=leads; this.deals=deals;
        this.fields=fields; this.tx=tx; this.model=model; this.features=features; this.enabled=features.ai();
        this.worker=worker; this.leaseSeconds=leaseSeconds; this.backoffSeconds=backoffSeconds;
    }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }

    private void available(Scope s) {
        Features.require(enabled);
        if(s.mode==Mode.VOICE) Features.require(features.voice());
    }

    private void authorize(Scope s,boolean write) {
        if(s.mode==null) throw invalid();
        if(!workspaces.scopeWorkspace(s.user,s.tenant,write).canAccessLeads())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!db.sql("select field_record_visible(?,?,false)").param(s.mode.lead()?"leads":"deals")
            .param(s.record).query(Boolean.class).single()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    AgentRun find(Scope s,UUID id) {
        return db.sql(SELECT+" and id=?").param(s.record).param(s.mode.name()).param(id)
            .query(AgentRun.class).optional().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public List<AgentActivity> activity(Principal user,UUID tenant) {
        if(!workspaces.scopeWorkspace(user,tenant,false).canAccessLeads())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return db.sql("""
            select r.id,coalesce(r.lead_id,r.deal_id) as record,coalesce(l.name,d.title) as title,
              r.mode,r.status,r.due_at,coalesce(l.version,d.version) as version
            from agent_runs r
            left join leads l on l.tenant_id=r.tenant_id and l.id=r.lead_id
            left join deals d on d.tenant_id=r.tenant_id and d.id=r.deal_id
            where r.tenant_id=? and r.actor=actor_id()
            order by (r.status in ('QUEUED','RUNNING')) desc,r.created_at desc limit 30
            """).param(tenant).query(AgentActivity.class).list();
    }

    @Transactional
    public List<AgentRun> history(Scope s) {
        authorize(s,false);
        return db.sql(SELECT+" order by created_at desc limit 20").param(s.record).param(s.mode.name())
            .query(AgentRun.class).list();
    }

    @Transactional
    public AgentRun submit(Scope s,AgentRequest input,UUID key) {
        authorize(s,true);
        available(s);
        if(input.version==null||input.version<1||input.delayMinutes==null||input.delayMinutes<0||input.delayMinutes>10080)
            throw invalid();
        var receipt=db.sql("select id,delay_minutes from agent_runs where tenant_id=? and actor=actor_id() and request_key=?")
            .param(s.tenant).param(key).query((rs,n)->Map.entry(rs.getObject(1,UUID.class),rs.getInt(2))).optional();
        if(receipt.isPresent()) {
            var old=find(s,receipt.get().getKey());
            if(old.version!=input.version||!receipt.get().getValue().equals(input.delayMinutes)) throw conflict();
            return old;
        }
        facts(s,input.version);
        if(db.sql("""
            select count(*)>=30 or count(*) filter(where status in ('QUEUED','RUNNING'))>=6
            from agent_runs where tenant_id=? and actor=actor_id()
            and (created_at>now()-interval '1 hour' or status in ('QUEUED','RUNNING'))
            """).param(s.tenant).query(Boolean.class).single())
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        UUID id=db.sql("""
            insert into agent_runs(tenant_id,request_key,mode,lead_id,deal_id,record_version,delay_minutes,due_at,available_at,model)
            select ?,?,?,?,?,?,?,due.at,due.at,? from (select now()+make_interval(mins=>?) as at) due on conflict do nothing returning id
            """).param(s.tenant).param(key).param(s.mode.name()).param(s.mode.lead()?s.record:null)
            .param(s.mode.lead()?null:s.record).param(input.version).param(input.delayMinutes)
            .param(LocalModel.MODEL).param(input.delayMinutes).query(UUID.class).optional().orElseThrow(AgentService::conflict);
        return find(s,id);
    }

    @Transactional
    public AgentRun review(Scope s,UUID id,AgentReview review) {
        authorize(s,true);
        var run=find(s,id);
        if(review.decision==null||review.draft==null||review.draft.length()>3000) throw invalid();
        String revision="";
        switch(review.decision) {
            case "APPROVED" -> {
                if(!run.status.equals("REVIEW")||review.draft.isBlank()) throw conflict();
                facts(s,run.version);
                revision=review.draft.strip();
            }
            case "REJECTED" -> { if(!run.status.equals("REVIEW")) throw conflict(); }
            case "CANCELLED" -> { if(!Set.of("QUEUED","RUNNING").contains(run.status)) throw conflict(); }
            default -> throw invalid();
        }
        // Cancelling clears the lease, so a worker that is still generating can no longer store its draft.
        String from=review.decision.equals("CANCELLED")?"status in ('QUEUED','RUNNING')":"status='REVIEW'";
        if(db.sql("update agent_runs set status=?,revision=?,reviewed_at=now(),lease_token=null,lease_until=null where tenant_id=? and id=? and "+from)
            .param(review.decision).param(revision).param(s.tenant).param(id).update()!=1) throw conflict();
        return find(s,id);
    }

    @Transactional
    public String script(Scope s,UUID id) {
        authorize(s,false);
        available(s);
        var run=find(s,id);
        if(s.mode!=Mode.VOICE||!Set.of("APPROVED","REVIEW").contains(run.status)) throw conflict();
        facts(s,run.version);
        return run.status.equals("APPROVED")?run.revision:run.draft;
    }

    @Transactional
    public String liveProject(Scope s,UUID id) {
        authorize(s,false);
        available(s);
        var run=find(s,id);
        if(s.mode!=Mode.VOICE||!run.status.equals("APPROVED"))throw conflict();
        String project=facts(s,run.version).getOrDefault("Project type","Other");
        return Set.of("Website","CRM","Product","IoT").contains(project)?project:"Other";
    }

    Map<String,String> facts(Scope s,long version) {
        String kind=s.mode.lead()?"leads":"deals";
        Map<String,String> facts=new TreeMap<>();
        var values=fields.values(s.user,s.tenant,kind,s.record);
        for(var field:fields.list(s.user,s.tenant,kind)) {
            if(!Set.of("Project type","Project brief","Target launch","Delivery phase","Next milestone","Milestone date","Next follow-up").contains(field.name())) continue;
            for(var v:values) if(v.fieldId().equals(field.id())) facts.put(field.name(),clean(v.value()));
        }
        if(s.mode.lead()) {
            var lead=leads.detail(s.user,s.tenant,s.record);
            if(lead.version()!=version||lead.converted()||lead.merged()||lead.archivedAt()!=null||lead.possibleDuplicate()) throw conflict();
            if(s.mode!=Mode.ENQUIRY) {
                // The single outreach check. Drafting, scripts, live turns and sending all pass through here.
                if(lead.optedOut()) throw conflict();
                if(!lead.permissionBasis().equals("CONSENT_RECORDED")||lead.ownerId()==null||
                    !facts.containsKey("Next follow-up")||facts.get("Next follow-up").compareTo(workspaces.today(s.tenant).toString())>0)
                    throw conflict();
                if(s.mode==Mode.EMAIL&&!lead.email().matches("[^\\s@]+@[^\\s@]+[.][^\\s@]+")) throw conflict();
                if(s.mode==Mode.VOICE&&(!lead.channel().equals("PHONE")||!lead.phone().matches("\\+[1-9][0-9]{6,14}"))) throw conflict();
            }
            facts.put("Source",lead.source());
        } else {
            var deal=deals.detail(s.user,s.tenant,s.record);
            if(deal.version()!=version||deal.archivedAt()!=null||!deal.outcome().equals(s.mode==Mode.PROPOSAL?"OPEN":"WON"))
                throw conflict();
            if(s.mode==Mode.HANDOVER&&!Set.of("Testing","Handover","Support","Complete").contains(facts.getOrDefault("Delivery phase","")))
                throw conflict();
            facts.put("Stage",clean(deal.stageName()));
            addDealFact(facts,"Deal details",deal.details());
            addDealFact(facts,"Client requirements",deal.requirements());
            addDealFact(facts,"Delivery team",deal.deliveryTeam());
        }
        facts.put("Today",workspaces.today(s.tenant).toString());
        return facts;
    }

    private void addDealFact(Map<String,String> facts,String label,String value) {
        if(value!=null && !value.isBlank()) {
            String redacted=clean(value);
            facts.put(label,redacted.substring(0,Math.min(redacted.length(),500)));
        }
    }

    private String clean(String value) {
        return value.replaceAll("\\S+@\\S+|https?://\\S+|\\+?\\d[\\d ()-]{10,}","[redacted]").strip();
    }

    @Scheduled(fixedDelay=1000)
    void poll() {
        if(!enabled||!worker) return;
        try { dispatch(); }
        catch(RuntimeException unavailable) {
            LOG.warn("Agent worker will retry type={}",unavailable.getClass().getSimpleName());
        }
    }

    /**
     * Runs at most one due job. The claim commits before the model starts, so no transaction stays open while it runs.
     * A crash leaves an expiring lease that any later worker can take over.
     */
    public boolean dispatch() {
        if(!enabled) return false;
        var claimed=tx.execute(status->db.sql("select * from claim_agent_run(?)").param(leaseSeconds).query(Claim.class).optional());
        if(claimed==null||claimed.isEmpty()) return false;
        var job=claimed.get();
        var s=new Scope(new Principal(job.issuer,job.subject,job.email),job.tenantId,job.recordId,Mode.valueOf(job.mode));
        try {
            var context=tx.execute(status->{
                var facts=current(s,job);
                db.sql(SELECT+" and status='APPROVED' order by reviewed_at desc limit 1")
                    .param(s.record).param(s.mode.name()).query(AgentRun.class).optional()
                    .ifPresent(old->facts.put("Previously approved wording only",clean(old.revision.substring(0,Math.min(old.revision.length(),450)))));
                return facts;
            });
            var output=model.generate(s.mode.task,context);
            tx.executeWithoutResult(status->{
                current(s,job);
                db.sql("""
                    update agent_runs set status='REVIEW',draft=?,tokens=?,finished_at=now(),failure='',lease_token=null,lease_until=null
                    where tenant_id=? and actor=actor_id() and id=? and status='RUNNING' and lease_token=?
                    """).param(output.draft()).param(output.tokens()).param(s.tenant).param(job.id).param(job.leaseToken).update();
            });
        } catch(ResponseStatusException refused) {
            // Lost access and changed records do not recover, so they are never retried.
            fail(job,refused.getStatusCode().value()==409?"RECORD_CHANGED":"ACCESS_LOST",false);
        } catch(IllegalArgumentException invalid) {
            fail(job,"INVALID_OUTPUT",true);
        } catch(InterruptedException stopping) {
            Thread.currentThread().interrupt();
            fail(job,"MODEL_UNAVAILABLE",true);
        } catch(Exception unavailable) {
            fail(job,"MODEL_UNAVAILABLE",true);
        }
        return true;
    }

    /** Restores the actor's context and repeats membership, record, version, consent, opt-out and lease checks. */
    private Map<String,String> current(Scope s,Claim job) {
        authorize(s,true);
        available(s);
        var run=find(s,job.id);
        if(!db.sql("select status='RUNNING' and lease_token is not distinct from ? from agent_runs where tenant_id=? and actor=actor_id() and id=?")
            .param(job.leaseToken).param(s.tenant).param(job.id).query(Boolean.class).single()) throw conflict();
        return facts(s,run.version);
    }

    // The token check makes this a no-op when the job was cancelled or taken over.
    private void fail(Claim job,String reason,boolean retry) {
        Integer delay=retry?Integer.valueOf(backoffSeconds):null;
        tx.executeWithoutResult(status->db.sql("select fail_agent_run(?,?,?,?,cast(? as integer))").param(job.tenantId).param(job.id)
            .param(job.leaseToken).param(reason).param(delay).query(Boolean.class).single());
        LOG.info("Agent run stopped reason={}",reason);
    }
}
