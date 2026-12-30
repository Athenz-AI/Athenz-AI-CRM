package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import com.jayway.jsonpath.JsonPath;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Selected explicitly by make test-load against data from scripts/load-data.sql. Requests pass the filters, security,
 * JSON, services, connection pool and PostgreSQL. They skip the network socket and the identity provider.
 */
@SpringBootTest(properties="crm.agents.enabled=false")
class LoadCheck {
    private static final int SECONDS=Integer.getInteger("load.seconds",20);
    // Owner, manager, two representatives and one new representative who owns nothing.
    private static final int[] PEOPLE={1,3,4,5,6};
    private record User(int workspace,int person) {
        String root() { return "/v1/workspaces/10000000-0000-4000-8000-"+"%012d".formatted(workspace); }
    }
    private record Sample(String operation,double millis) {}
    @Autowired WebApplicationContext context;
    private MockMvc mvc;
    private final ThreadLocal<String> cursor=new ThreadLocal<>();
    private final AtomicInteger failures=new AtomicInteger();

    @Test void run() throws Exception {
        assertThat(System.getenv("DB_URL")).contains("/crm_load");
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(HttpBoundary.class)).apply(springSecurity()).build();
        var small=new ArrayList<User>();
        for(int w=1;w<=20;w++) for(int p:PEOPLE) small.add(new User(w,p));
        var large=new ArrayList<User>();
        for(int i=0;i<20;i++) large.add(new User(21,PEOPLE[i%5]));
        measure("warm-up",small,8);
        boolean passed=report("100 users, 20 workspaces of 10,000 leads",measure("",small,SECONDS));
        passed&=report("20 users, one workspace of 100,000 leads",measure("",large,SECONDS));
        assertThat(failures).hasValue(0);
        assertThat(passed).as("p95 at most 300 ms for reads and 500 ms for writes").isTrue();
    }

    private Queue<Sample> measure(String label,List<User> users,int seconds) throws Exception {
        var samples=new ConcurrentLinkedQueue<Sample>();
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        try(var pool=Executors.newFixedThreadPool(users.size())) {
            var tasks=new ArrayList<Future<?>>();
            for(int i=0;i<users.size();i++) {
                var user=users.get(i);
                var random=new Random(i);
                tasks.add(pool.submit(()->{
                    Thread.sleep(random.nextInt(1000));
                    // One request a second on average, half of the per-session limit.
                    while(System.nanoTime()<end) { act(user,random,samples); Thread.sleep(500+random.nextInt(1000)); }
                    return null;
                }));
            }
            for(var task:tasks) task.get(seconds+120,TimeUnit.SECONDS);
        }
        return samples;
    }

    private void act(User user,Random random,Queue<Sample> samples) throws Exception {
        String root=user.root();
        int pick=random.nextInt(100);
        if(pick<22) { call("read lead list",user,get(root+"/leads"),samples); return; }
        if(pick<24) { call("read dashboard",user,get(root+"/dashboard").param("days","365"),samples); return; }
        if(pick<26) { call("read tasks",user,get(root+"/tasks").param("owner","ALL"),samples); return; }
        if(pick<30) {
            call("read search",user,post(root+"/search").with(csrf()).contentType("application/json").content("{\"text\":\"person77\"}"),samples);
            return;
        }
        if(pick<45) {
            String stages=call("read pipelines",user,get(root+"/pipelines"),samples);
            String pipeline=JsonPath.read(stages,"$[0].id"),stage=JsonPath.read(stages,"$[0].stages["+random.nextInt(6)+"].id");
            call("read board column",user,get(root+"/deals").param("pipelineId",pipeline).param("stageId",stage),samples);
            return;
        }
        if(pick<55) { call("read contact list",user,get(root+"/contacts"),samples); return; }
        if(pick<60) { call("read account list",user,get(root+"/accounts"),samples); return; }
        if(pick<65) {
            call("write create lead",user,post(root+"/leads").with(csrf()).header("Idempotency-Key",UUID.randomUUID()).contentType("application/json").content("""
                {"name":"Load lead","company":"","email":"new%s@load.example.test","phone":"","domain":"","source":"OTHER",
                 "channel":"OTHER","provenance":"Synthetic load data","permissionBasis":"UNKNOWN"}
                """.formatted(UUID.randomUUID())),samples);
            return;
        }
        String page=call("read lead list",user,get(root+"/leads"),samples),next=cursor.get();
        List<String> ids=JsonPath.read(page,"$[*].id");
        if(ids.isEmpty()) return;
        String id=ids.get(random.nextInt(ids.size()));
        if(pick<75&&next!=null) call("read next page",user,get(root+"/leads").param("after",next),samples);
        else if(pick<75) call("read search",user,post(root+"/search").with(csrf()).contentType("application/json").content("{\"text\":\"studio 12\"}"),samples);
        else if(pick<85) call("read lead",user,get(root+"/leads/"+id),samples);
        else if(pick<95) call("read duplicates",user,get(root+"/leads/"+id+"/candidates"),samples);
        else {
            String lead=call("read lead",user,get(root+"/leads/"+id),samples);
            int version=JsonPath.read(lead,"$.version");
            call("write edit lead",user,patch(root+"/leads/"+id).with(csrf()).contentType("application/json").content("""
                {"version":%d,"name":"Edited lead","company":"","email":"","phone":"","domain":""}
                """.formatted(version)),samples);
        }
    }

    private String call(String operation,User user,MockHttpServletRequestBuilder request,Queue<Sample> samples) throws Exception {
        String subject="load-"+user.workspace+"-"+user.person;
        long start=System.nanoTime();
        var response=mvc.perform(request.with(oidcLogin().idToken(token->token.issuer("https://load.example.test").subject(subject)
            .claim("email",subject+"@example.test").claim("email_verified",true)))).andReturn().getResponse();
        samples.add(new Sample(operation,(System.nanoTime()-start)/1e6));
        // Two people may edit the same lead. A clean conflict is correct behaviour.
        if(response.getStatus()>=400&&!(operation.equals("write edit lead")&&response.getStatus()==409)) {
            if(failures.incrementAndGet()<=5) System.out.println("LOAD unexpected "+operation+" "+response.getStatus());
            return "[]";
        }
        cursor.set(response.getHeader(Cursors.HEADER));
        return response.getContentAsString();
    }

    private boolean report(String title,Queue<Sample> samples) {
        System.out.printf("LOAD %s: %d requests, %.0f per second%n",title,samples.size(),samples.size()/(double)SECONDS);
        var groups=new TreeMap<String,List<Double>>();
        for(var sample:samples) {
            groups.computeIfAbsent(sample.operation,k->new ArrayList<>()).add(sample.millis);
            groups.computeIfAbsent(sample.operation.startsWith("read")?"ALL READS":"ALL WRITES",k->new ArrayList<>()).add(sample.millis);
        }
        boolean passed=true;
        for(var group:groups.entrySet()) {
            var values=group.getValue().stream().sorted().toList();
            double p95=at(values,.95);
            System.out.printf("LOAD   %-18s n=%-5d p50=%-6.0f p95=%-6.0f p99=%-6.0f max=%.0f ms%n",group.getKey(),values.size(),
                at(values,.5),p95,at(values,.99),values.getLast());
            if(group.getKey().equals("ALL READS")) passed&=p95<=300;
            if(group.getKey().equals("ALL WRITES")) passed&=p95<=500;
        }
        return passed;
    }
    private static double at(List<Double> values,double rank) {
        return values.get(Math.min(values.size()-1,(int)Math.ceil(values.size()*rank)-1));
    }
}
