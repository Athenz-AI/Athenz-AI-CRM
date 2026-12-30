package ai.athenz.crm;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;

class HttpBoundaryTest {
    private final HttpBoundary filter = new HttpBoundary(java.time.Clock.fixed(java.time.Instant.ofEpochMilli(7200000),java.time.ZoneOffset.UTC),true,3,"CF-Connecting-IP");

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

    private int anonymous(String path,String peer,String forwarded) throws Exception {
        var request = new MockHttpServletRequest("GET",path);
        request.setRemoteAddr(peer);
        if (forwarded != null) request.addHeader("CF-Connecting-IP",forwarded);
        var response = new MockHttpServletResponse();
        filter.doFilter(request,response,new MockFilterChain());
        assertEquals("max-age=31536000",response.getHeader("Strict-Transport-Security"));
        if (response.getStatus()==429) assertEquals("60",response.getHeader("Retry-After"));
        return response.getStatus();
    }

    @Test void signInLimitFollowsTheTunnelAddressOnly() throws Exception {
        String login = "/oauth2/authorization/keycloak";
        for (int i=0;i<3;i++) assertEquals(200,anonymous(login,"127.0.0.1","198.51.100.7"));
        assertEquals(429,anonymous(login,"127.0.0.1","198.51.100.7"));
        assertEquals(429,anonymous("/v1/session","127.0.0.1","198.51.100.7"));
        assertEquals(200,anonymous(login,"127.0.0.1","198.51.100.8"));
        // A direct client cannot escape its own limit by inventing addresses.
        for (int i=0;i<3;i++) assertEquals(200,anonymous(login,"203.0.113.9","198.51.100."+(20+i)));
        assertEquals(429,anonymous(login,"203.0.113.9","198.51.100.99"));
        // Addresses in one IPv6 /64 share a limit.
        for (int i=1;i<4;i++) assertEquals(200,anonymous(login,"127.0.0.1","2001:db8:1:2::"+i));
        assertEquals(429,anonymous(login,"127.0.0.1","2001:db8:1:2:ffff::9"));
        assertEquals(200,anonymous("/assets/app.js","203.0.113.9",null));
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
