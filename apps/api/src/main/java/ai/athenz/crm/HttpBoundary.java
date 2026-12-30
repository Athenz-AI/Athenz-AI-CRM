package ai.athenz.crm;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(-150)
public class HttpBoundary extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(HttpBoundary.class);
    private final java.time.Clock clock;

    private final boolean strictTransport;
    private final AddressLimit addresses;

    @org.springframework.beans.factory.annotation.Autowired
    HttpBoundary(@Value("${crm.strict-transport:false}") boolean strictTransport,
                 @Value("${crm.anonymous-limit:60}") int anonymousLimit,
                 @Value("${crm.client-address-header:}") String addressHeader) {
        this(java.time.Clock.systemUTC(),strictTransport,anonymousLimit,addressHeader);
    }
    HttpBoundary(java.time.Clock clock,boolean strictTransport,int anonymousLimit,String addressHeader) {
        this.clock = clock;
        this.strictTransport = strictTransport;
        this.addresses = new AddressLimit(anonymousLimit,addressHeader);
    }

    public static void error(HttpServletRequest req, HttpServletResponse res, int status) throws IOException {
        HttpStatus code = HttpStatus.resolve(status);
        if (code == null) code = HttpStatus.INTERNAL_SERVER_ERROR;
        error(req,res,status,code.name(),code.getReasonPhrase());
    }

    /** Callers pass fixed text only. Never request input. */
    static void error(HttpServletRequest req, HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getWriter().printf("{\"code\":\"%s\",\"message\":\"%s\",\"request_id\":\"%s\"}",code,message,req.getAttribute("requestId"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        UUID requestId = UUID.randomUUID();
        long started = System.nanoTime();
        req.setAttribute("requestId", requestId);
        res.setHeader("X-Request-ID", requestId.toString());
        res.setHeader("Cache-Control", "private, no-store");
        res.setHeader("Referrer-Policy", "no-referrer");
        res.setHeader("Permissions-Policy", "camera=(), microphone=(self), geolocation=()");
        res.setHeader("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; "
                + "img-src 'self' data:; font-src 'self'; connect-src 'self' https://0.peerjs.com wss://0.peerjs.com; media-src 'self' blob:; base-uri 'none'; "
                + "frame-ancestors 'none'; form-action 'self'");
        // The tunnel ends TLS, so the application never sees HTTPS and must send this itself.
        if (strictTransport) res.setHeader("Strict-Transport-Security", "max-age=31536000");
        String path = req.getRequestURI();
        MDC.put("request_id",requestId.toString());
        try {
            if (req.getRequestURI().startsWith("/v1/") &&
                    (req.getContentLengthLong() > (req.getRequestURI().matches("/v1/workspaces/[0-9a-f-]{36}/agents/[0-9a-f-]{36}/[0-9a-f-]{36}/conversation") ? 650000
                        : "POST".equals(req.getMethod()) && path.matches("/v1/workspaces/[0-9a-f-]{36}/imports") ? 5_242_880 : 16384) || req.getHeader("Transfer-Encoding") != null)) {
                error(req,res,413);
                return;
            }
            HttpSession session = req.getSession(false);
            boolean signIn = path.startsWith("/oauth2/") || path.startsWith("/login");
            if ((signIn || (session == null && path.startsWith("/v1/"))) && !addresses.allow(req,clock.millis()/60000)) {
                res.setHeader("Retry-After","60");
                error(req,res,429);
                return;
            }
            if (session != null && req.getRequestURI().startsWith("/v1/")) {
                long now = clock.millis();
                if (now-session.getCreationTime() > 3600000) {
                    session.invalidate();
                    error(req,res,401);
                    return;
                }
                if (!allow(session,now/60000)) {
                    error(req,res,429);
                    return;
                }
            }
            chain.doFilter(req,res);
            // The route template, never the real path or query, which can hold identifiers and codes.
            Object route = req.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            log.info("HTTP completed method={} route={} status={} ms={}",req.getMethod(),route == null ? "-" : route,
                res.getStatus(),(System.nanoTime()-started)/1_000_000);
        } finally {
            MDC.remove("request_id");
        }
    }

    private boolean allow(HttpSession session, long minute) {
        synchronized (session) {
            Long previous = (Long)session.getAttribute("minute");
            int count = previous != null && previous == minute ? (int)session.getAttribute("count") : 0;
            session.setAttribute("count",count+1);
            session.setAttribute("minute",minute);
            return count < 120;
        }
    }
}
