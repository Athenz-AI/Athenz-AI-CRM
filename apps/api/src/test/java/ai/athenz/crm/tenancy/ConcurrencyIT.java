package ai.athenz.crm.tenancy;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties="spring.datasource.hikari.maximum-pool-size=2")
class ConcurrencyIT {
    @Autowired WorkspaceService service;
    @Autowired TransactionTemplate tx;

    @Test void concurrentCreationAndPayloadMismatch() throws Exception {
        var a = new WorkspaceService.Principal("https://issuer.example.test",randomUUID().toString(),"race@example.test");
        UUID key = randomUUID();
        var barrier = new CyclicBarrier(2);
        Callable<UUID> operation = () -> tx.execute(s -> {
            try {
                barrier.await(10,TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return service.create(a,"East",key,randomUUID());
        });
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(operation);
            var second = workers.submit(operation);
            assertThat(first.get(15,TimeUnit.SECONDS)).isEqualTo(second.get(15,TimeUnit.SECONDS));
        }
        assertThatThrownBy(() -> service.create(a,"West",key,randomUUID())).isInstanceOf(ResponseStatusException.class);
        assertThat(service.list(a,null,null)).hasSize(1);
    }
}
