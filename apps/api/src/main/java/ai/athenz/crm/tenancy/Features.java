package ai.athenz.crm.tenancy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Optional outbound and AI features. Each is off unless this server turns it on. */
@Component
public record Features(@Value("${crm.agents.enabled:false}") boolean ai,@Value("${crm.voice.enabled:false}") boolean voice,
                       @Value("${crm.gmail.enabled:false}") boolean gmail) {
    public static void require(boolean enabled) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
