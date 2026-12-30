package ai.athenz.crm.agents;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.function.ToDoubleFunction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Queue totals for monitoring, read at most every ten seconds. */
@Component
class QueueMetrics {
    record Stats(long waiting,double oldestSeconds,long running,long failedLastHour) {}
    private final JdbcClient db;
    private Stats stats;
    private long expires;

    QueueMetrics(JdbcClient db,MeterRegistry registry) {
        this.db=db;
        gauge(registry,"crm.agent.jobs.waiting",Stats::waiting);
        gauge(registry,"crm.agent.jobs.oldest.seconds",Stats::oldestSeconds);
        gauge(registry,"crm.agent.jobs.running",Stats::running);
        gauge(registry,"crm.agent.jobs.failed.last.hour",Stats::failedLastHour);
    }
    private void gauge(MeterRegistry registry,String name,ToDoubleFunction<Stats> value) {
        // Micrometer reports NaN when the database is down. Monitoring treats that as a failure.
        Gauge.builder(name,this,metrics->value.applyAsDouble(metrics.read())).register(registry);
    }
    synchronized Stats read() {
        if(stats==null||System.nanoTime()-expires>0) {
            stats=db.sql("select * from agent_queue_stats()").query(Stats.class).single();
            expires=System.nanoTime()+10_000_000_000L;
        }
        return stats;
    }
}
