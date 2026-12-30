package ai.athenz.crm.agents;

import ai.athenz.crm.deals.DealService;
import ai.athenz.crm.fields.FieldService;
import ai.athenz.crm.leads.LeadService;
import ai.athenz.crm.tenancy.Role;
import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.sql.DriverManager;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static ai.athenz.crm.agents.AgentService.*;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Jobs must survive a restart, run once and stop when the actor loses access. */
@SpringBootTest(properties="crm.agents.enabled=true")
class JobIT {
    @Autowired WorkspaceService workspaces;
    @Autowired JdbcClient db;
    @Autowired LeadService leads;
    @Autowired DealService deals;
    @Autowired FieldService fields;
    @Autowired TransactionTemplate tx;
    @MockitoBean LocalModel model;
    private final Principal owner=principal();
    private UUID tenant;

    @BeforeEach void setup() throws Exception {
        // Every test shares one queue. Retire due work left by earlier tests.
        for(Job job;(job=claim(3600))!=null;) release(job);
        tenant=workspaces.create(owner,"Jobs",randomUUID(),randomUUID());
        when(model.generate(anyString(),anyMap())).thenReturn(new LocalModel.Output("Draft",1));
    }
    private record Job(UUID tenantId,UUID id,UUID leaseToken) {}

    private static Principal principal() {
        String subject=randomUUID().toString();
        return new Principal("https://issuer.example.test",subject,subject+"@example.test");
    }
    /** A process with no memory of earlier work, as after a restart. */
    private AgentService process(int leaseSeconds) {
        return new AgentService(db,workspaces,leads,deals,fields,tx,model,new ai.athenz.crm.tenancy.Features(true,true,false),false,leaseSeconds,0);
    }
    private Job claim(int seconds) {
        return tx.execute(s->db.sql("select tenant_id,id,lease_token from claim_agent_run(?)").param(seconds).query(Job.class).optional()).orElse(null);
    }
    private boolean release(Job job) {
        return tx.execute(s->db.sql("select fail_agent_run(?,?,?,'TIMED_OUT',null)").param(job.tenantId).param(job.id)
            .param(job.leaseToken).query(Boolean.class).single());
    }
    private Scope lead(Principal user) {
        UUID id=tx.execute(s->{
            workspaces.scopeWorkspace(user,tenant,true);
            db.sql("select set_config('crm.request',gen_random_uuid()::text,true)").query(String.class).single();
            return db.sql("""
                insert into leads(tenant_id,owner_id,created_by,request_key,fingerprint,name,source,channel,provenance,permission_basis)
                values (workspace_id(),(select id from members where actor=actor_id()),actor_id(),gen_random_uuid(),sha256('x'),
                        'Example','EVENT','PHONE','Synthetic','UNKNOWN') returning id
                """).query(UUID.class).single();
        });
        return new Scope(user,tenant,id,Mode.ENQUIRY);
    }
    private UUID submit(Scope scope) {
        return tx.execute(s->process(60).submit(scope,new AgentRequest(Mode.ENQUIRY,1L,0),randomUUID())).id();
    }
    private AgentRun run(Scope scope) { return tx.execute(s->process(60).history(scope)).getFirst(); }

    /** Reads as the migration role, because a revoked actor and other members cannot see the row. */
    private String stored(UUID id) throws Exception {
        try(var connection=DriverManager.getConnection(System.getenv("DB_URL"),"crm_migrator",System.getenv("MIGRATION_PASSWORD"));
            var statement=connection.createStatement()) {
            statement.execute("set crm.tenant='"+tenant+"'");
            var row=statement.executeQuery("select concat_ws(' ',status,nullif(failure,''),nullif(draft,'')) from agent_runs where id='"+id+"'");
            assertThat(row.next()).isTrue();
            return row.getString(1);
        }
    }

    @Test void dueJobRunsAfterARestartWithoutAnyoneOpeningThePage() throws Exception {
        var scope=lead(owner);
        UUID id=submit(scope);
        assertThat(process(60).dispatch()).isTrue();
        assertThat(stored(id)).isEqualTo("REVIEW Draft");
        assertThat(process(60).dispatch()).isFalse();
        verify(model,times(1)).generate(anyString(),anyMap());
    }

    @Test void futureJobWaitsAndTheModelRunsOutsideATransaction() throws Exception {
        var scope=lead(owner);
        tx.execute(s->process(60).submit(scope,new AgentRequest(Mode.ENQUIRY,1L,15),randomUUID()));
        assertThat(process(60).dispatch()).isFalse();
        submit(lead(owner));
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new LocalModel.Output("Outside",1);
        });
        assertThat(process(60).dispatch()).isTrue();
        assertThat(run(scope).status()).isEqualTo("QUEUED");
    }

    @Test void killedWorkerIsRecoveredAfterItsLeaseAndFailsAfterTheLastAttempt() throws Exception {
        UUID id=submit(lead(owner));
        assertThat(claim(1).id()).isEqualTo(id);
        assertThat(process(60).dispatch()).as("A live lease is respected").isFalse();
        Thread.sleep(1100);
        assertThat(process(60).dispatch()).isTrue();
        assertThat(stored(id)).isEqualTo("REVIEW Draft");

        var second=lead(owner);
        UUID lost=submit(second);
        for(int attempt=0;attempt<3;attempt++) { assertThat(claim(1).id()).isEqualTo(lost); Thread.sleep(1100); }
        assertThat(process(60).dispatch()).isFalse();
        assertThat(stored(lost)).isEqualTo("FAILED TIMED_OUT");
        assertThat(submit(second)).as("The record accepts new work again").isNotEqualTo(lost);
    }

    @Test void temporaryFailuresRetryWithBackoffThenStop() throws Exception {
        var scope=lead(owner);
        submit(scope);
        when(model.generate(anyString(),anyMap())).thenThrow(new java.io.IOException("private detail"));
        assertThat(process(60).dispatch()).isTrue();
        assertThat(run(scope)).extracting(AgentRun::status,AgentRun::failure).containsExactly("QUEUED","MODEL_UNAVAILABLE");
        doThrow(new IllegalArgumentException()).when(model).generate(anyString(),anyMap());
        assertThat(process(60).dispatch()).isTrue();
        assertThat(process(60).dispatch()).isTrue();
        assertThat(run(scope)).extracting(AgentRun::status,AgentRun::failure).containsExactly("FAILED","INVALID_OUTPUT");
        assertThat(process(60).dispatch()).isFalse();

        var delayed=lead(owner);
        submit(delayed);
        new AgentService(db,workspaces,leads,deals,fields,tx,model,new ai.athenz.crm.tenancy.Features(true,true,false),false,60,30).dispatch();
        assertThat(run(delayed).status()).isEqualTo("QUEUED");
        assertThat(process(60).dispatch()).as("Backoff has not elapsed").isFalse();
    }

    @Test void expiredWorkerCannotOverwriteANewerResult() throws Exception {
        UUID id=submit(lead(owner));
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            if(calls.getAndIncrement()>0) return new LocalModel.Output("Newer",2);
            Thread.sleep(1100);
            assertThat(process(60).dispatch()).isTrue();
            return new LocalModel.Output("Stale",1);
        });
        process(1).dispatch();
        assertThat(calls).hasValue(2);
        assertThat(stored(id)).isEqualTo("REVIEW Newer");
    }

    @Test void concurrentWorkersNeverShareAJob() throws Exception {
        var expected=new HashSet<UUID>();
        for(int i=0;i<6;i++) expected.add(submit(lead(owner)));
        var claimed=new ConcurrentLinkedQueue<UUID>();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(6)) {
            var work=new ArrayList<Future<?>>();
            for(int i=0;i<6;i++) work.add(pool.submit(()->{
                start.await();
                for(Job job;(job=claim(60))!=null;) claimed.add(job.id());
                return null;
            }));
            start.countDown();
            for(var task:work) task.get(20,TimeUnit.SECONDS);
        }
        // SKIP LOCKED may let a worker stop early, but no job is ever handed out twice.
        for(Job job;(job=claim(60))!=null;) claimed.add(job.id());
        assertThat(claimed).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test void revokedMembersJobDoesNotRun() throws Exception {
        var rep=principal();
        workspaces.invite(owner,tenant,rep.email(),Role.REP,randomUUID(),randomUUID());
        UUID member=workspaces.accept(rep,tenant,randomUUID(),randomUUID());
        UUID id=submit(lead(rep));
        workspaces.revoke(owner,tenant,member,randomUUID());
        assertThat(process(60).dispatch()).isTrue();
        verifyNoInteractions(model);
        assertThat(stored(id)).isEqualTo("FAILED ACCESS_LOST");
    }

    @Test void accessLostDuringGenerationDiscardsTheDraft() throws Exception {
        var rep=principal();
        workspaces.invite(owner,tenant,rep.email(),Role.REP,randomUUID(),randomUUID());
        UUID member=workspaces.accept(rep,tenant,randomUUID(),randomUUID());
        UUID id=submit(lead(rep));
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            workspaces.revoke(owner,tenant,member,randomUUID());
            return new LocalModel.Output("Late",1);
        });
        process(60).dispatch();
        assertThat(stored(id)).isEqualTo("FAILED ACCESS_LOST");
    }

    @Test void changedRecordFailsAndCancellationBeatsALateResult() throws Exception {
        var scope=lead(owner);
        UUID id=submit(scope);
        tx.executeWithoutResult(s->{
            workspaces.scopeWorkspace(owner,tenant,true);
            db.sql("select set_config('crm.request',gen_random_uuid()::text,true)").query(String.class).single();
            db.sql("update leads set name='Changed',version=version+1 where id=?").param(scope.record()).update();
        });
        process(60).dispatch();
        verifyNoInteractions(model);
        assertThat(stored(id)).isEqualTo("FAILED RECORD_CHANGED");

        var other=lead(owner);
        UUID cancelled=submit(other);
        when(model.generate(anyString(),anyMap())).thenAnswer(call->{
            tx.execute(s->process(60).review(other,cancelled,new AgentReview(Mode.ENQUIRY,"CANCELLED","")));
            return new LocalModel.Output("Late",1);
        });
        process(60).dispatch();
        assertThat(stored(cancelled)).isEqualTo("CANCELLED");
    }

    @Test void runtimeRoleCannotForgeALeaseOrReadTheQueueDirectly() {
        UUID id=submit(lead(owner));
        assertThat(tx.<Integer>execute(s->db.sql("select count(*) from agent_runs").query(Integer.class).single())).isZero();
        var job=claim(60);
        assertThat(job.id()).isEqualTo(id);
        assertThat(release(new Job(job.tenantId(),job.id(),randomUUID()))).isFalse();
        for(String denied:new String[]{"update agent_runs set attempts=0","update agent_runs set available_at=now()",
            "insert into agent_runs(tenant_id,status) values (workspace_id(),'RUNNING')","select * from claim_agent_run(0)"})
            assertThatThrownBy(()->tx.executeWithoutResult(s->{ workspaces.scopeWorkspace(owner,tenant,true); db.sql(denied).query().listOfRows(); }))
                .hasRootCauseInstanceOf(java.sql.SQLException.class);
        assertThat(release(job)).isTrue();
    }
}
