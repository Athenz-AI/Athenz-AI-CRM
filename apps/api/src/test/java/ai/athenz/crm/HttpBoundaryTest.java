package ai.athenz.crm;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;

class HttpBoundaryTest {
    private final HttpBoundary filter = new HttpBoundary(java.time.Clock.fixed(java.time.Instant.ofEpochMilli(7200000),java.time.ZoneOffset.UTC));

    private int invoke(MockHttpSession session) throws Exception {
        var request = new MockHttpServletRequest("GET","/v1/session");
        request.setSession(session);
        var response = new MockHttpServletResponse();
        filter.doFilter(request,response,new MockFilterChain());
        return response.getStatus();
    }

    @Test void absoluteExpiry() throws Exception {
        var session = new MockHttpSession() {
            @Override public long getCreationTime() { return 1; }
        };
        assertEquals(401,invoke(session));
        assertTrue(session.isInvalid());
    }

    @Test void sessionLimit() throws Exception {
        var session = new MockHttpSession();
        session.setAttribute("minute",120L);
        session.setAttribute("count",119);
        assertEquals(200,invoke(session));
        assertEquals(429,invoke(session));
        assertEquals(200,invoke(new MockHttpSession()));
    }
}
