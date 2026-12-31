package ai.athenz.crm.agents;

import ai.athenz.crm.tenancy.Features;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import ai.athenz.crm.leads.LeadService;
import java.util.*;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static ai.athenz.crm.agents.AgentService.*;

@Service
public class GmailService {
    record MailStatus(boolean available,boolean connected,String sender) {}
    record MailApproval(String draft,String recipient,String evidence) {}
    record Delivery(String state,String recipient) {}
    private final WorkspaceService workspaces;
    private final AgentService agents;
    private final LeadService leads;
    private final JdbcClient db;
    private final GoogleMail google;
    private final TransactionTemplate tx;
    private final Features features;
    GmailService(WorkspaceService workspaces,AgentService agents,LeadService leads,JdbcClient db,GoogleMail google,TransactionTemplate tx,Features features) {
        this.workspaces=workspaces;this.agents=agents;this.leads=leads;this.db=db;this.google=google;this.tx=tx;this.features=features;
    }
    private boolean authorize(Principal user,UUID tenant,boolean write) {
        if(!workspaces.scopeWorkspace(user,tenant,write).canAccessLeads()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(write)Features.require(features.gmail());
        boolean allowed=features.gmail()&&google.configured()&&google.sender().equalsIgnoreCase(user.email());
        if(write&&!allowed)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return allowed;
    }
    String binding(Principal user,UUID tenant){return tenant+"|"+user.issuer()+"|"+user.subject();}
    private Optional<String> credential(UUID tenant) {
        return db.sql("select encrypted_token from gmail_accounts where tenant_id=? and actor=actor_id() and sender=?")
            .param(tenant).param(google.sender()).query(String.class).optional();
    }
    @Transactional
    public MailStatus status(Principal user,UUID tenant) {
        boolean eligible=authorize(user,tenant,false);
        return new MailStatus(eligible,eligible&&credential(tenant).isPresent(),eligible?google.sender():"");
    }
    @Transactional
    public void store(Principal user,UUID tenant,String token) {
        authorize(user,tenant,true);
        db.sql("""
            insert into gmail_accounts(tenant_id,sender,encrypted_token) values(?,?,?)
            on conflict(tenant_id,actor) do update set sender=excluded.sender,encrypted_token=excluded.encrypted_token,updated_at=now()
            """).param(tenant).param(google.sender()).param(token).update();
    }
    @Transactional
    public void remove(Principal user,UUID tenant) {
        authorize(user,tenant,false);
        db.sql("delete from gmail_accounts where tenant_id=? and actor=actor_id()").param(tenant).update();
    }
    @Transactional
    public Delivery delivery(Principal user,UUID tenant,UUID record,UUID run) {
        authorize(user,tenant,false);
        var lead=leads.detail(user,tenant,record);
        agents.find(new Scope(user,tenant,record,Mode.EMAIL),run);
        return db.sql("select state,recipient from gmail_delivery where tenant_id=? and actor=actor_id() and run_id=?")
            .param(tenant).param(run).query(Delivery.class).optional().orElse(new Delivery("UNSENT",lead.email()));
    }
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT);}

    private boolean moveDelivery(UUID tenant,UUID run,String from,String to,String provider) {
        return db.sql("update gmail_delivery set state=?,provider_id=? where tenant_id=? and actor=actor_id() and run_id=? and state=?")
            .param(to).param(provider).param(tenant).param(run).param(from).update()==1;
    }

    public Delivery approve(Principal user,UUID tenant,UUID record,UUID run,MailApproval approval) {
        if(approval.evidence==null||approval.evidence.strip().length()<8||approval.evidence.length()>300||
            approval.draft==null||approval.draft.isBlank()||approval.draft.length()>3000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var scope=new Scope(user,tenant,record,Mode.EMAIL);
        String token=tx.execute(status->{
            authorize(user,tenant,true);
            agents.find(scope,run);
            return credential(tenant).orElseThrow(GmailService::conflict);
        });
        String access=google.access(token,binding(user,tenant));
        String recipient=tx.execute(status->{
            authorize(user,tenant,true);
            if(credential(tenant).filter(token::equals).isEmpty()) throw conflict();
            var current=agents.find(scope,run);
            var context=agents.facts(scope,current.version());
            String email=leads.detail(user,tenant,record).email();
            String domain=email.substring(email.indexOf('@')+1).toLowerCase(Locale.ROOT);
            if(!email.equals(approval.recipient)||!email.matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,63}")||
               domain.matches("(.+[.])?(test|invalid|localhost|example|example[.](com|net|org))")||
               email.equalsIgnoreCase(user.email()))throw conflict();
            if(current.status().equals("REVIEW")) agents.review(scope,run,new AgentReview(Mode.EMAIL,"APPROVED",approval.draft));
            else if(!current.status().equals("APPROVED")||!current.revision().equals(approval.draft)) throw conflict();
            if(db.sql("select count(*)>=10 from gmail_delivery where tenant_id=? and actor=actor_id() and submitted_at>now()-interval '1 hour'")
                .param(tenant).query(Boolean.class).single()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            if(db.sql("""
                insert into gmail_delivery(tenant_id,run_id,lead_id,follow_up,recipient,sender,evidence)
                values(?,?,?,?,?,?,?) on conflict do nothing
                """).param(tenant).param(run).param(record).param(LocalDate.parse(context.get("Next follow-up")))
                .param(email).param(google.sender()).param(approval.evidence.strip()).update()!=1)throw conflict();
            return email;
        });
        // Repeat every check in the transaction that commits SENDING. An opt-out takes the same workspace lock, so it
        // either cancels the reservation first or is told that this one message is already on its way.
        try {
            tx.executeWithoutResult(status->{
                authorize(user,tenant,true);
                if(credential(tenant).filter(token::equals).isEmpty()) throw conflict();
                var current=agents.find(scope,run);
                agents.facts(scope,current.version());
                if(!current.status().equals("APPROVED")||!leads.detail(user,tenant,record).email().equals(recipient)||
                    !moveDelivery(tenant,run,"PENDING","SENDING",""))throw conflict();
            });
        } catch(ResponseStatusException refused) {
            tx.executeWithoutResult(status->{
                workspaces.scopeWorkspace(user,tenant,true);
                moveDelivery(tenant,run,"PENDING","CANCELLED","");
            });
            throw refused;
        }
        // A committed reservation prevents a repeated request from submitting the message again.
        var receipt=google.send(access,recipient,approval.draft.strip());
        tx.executeWithoutResult(status->{
            authorize(user,tenant,true);
            moveDelivery(tenant,run,"SENDING",receipt.state(),receipt.id());
        });
        return new Delivery(receipt.state(),recipient);
    }
}
