package ai.athenz.crm.agents;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoogleMailTest {
    @Test void transportDetectsDenialsAndAmbiguousResponses() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",req->{
            int status=Integer.parseInt(req.getRequestURI().getPath().substring(1));
            byte[] data=("{\"method\":\""+req.getRequestMethod()+"\"}").getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(status,data.length);
            try(var stream=req.getResponseBody()){stream.write(data);}
        });
        server.start();
        try {
            var transport=new GoogleTransport();
            String url="http://127.0.0.1:"+server.getAddress().getPort()+"/";
            assertEquals("GET",transport.json(url+"200",null,"access").get("method").asString());
            assertEquals("POST",transport.json(url+"200","test=1",null).get("method").asString());
            assertEquals("POST",transport.json(url+"200","{}","access").get("method").asString());
            assertEquals(403,assertThrows(ResponseStatusException.class,()->transport.json(url+"401",null,null)).getStatusCode().value());
            assertEquals(502,assertThrows(ResponseStatusException.class,()->transport.json(url+"503",null,null)).getStatusCode().value());
        } finally { server.stop(0); }
    }

    @Test void rejectMismatchedIdentityMissingScopeAndInvalidRefresh() {
        var transport=mock(GoogleTransport.class);
        var google=new GoogleMail("id","secret","sender@example.test","00".repeat(32),"http://localhost:5174",transport);
        var json=new ObjectMapper();
        var grant=json.readTree("{\"refresh_token\":\"r\",\"access_token\":\"t\",\"scope\":\""+GoogleMail.SEND+"\"}");
        when(transport.json(contains("/token"),anyString(),isNull()))
            .thenReturn(json.readTree("{}")).thenReturn(json.readTree("{\"access_token\":\"t\"}"))
            .thenReturn(json.readTree("{\"access_token\":\"t\",\"refresh_token\":\"r\"}")).thenReturn(grant);
        when(transport.json(contains("userinfo"),isNull(),eq("t"))).thenReturn(json.readTree("{}"))
            .thenReturn(json.readTree("{\"email_verified\":true,\"email\":\"other@example.test\"}"));
        for(int i=0;i<5;i++)assertThrows(ResponseStatusException.class,()->google.exchange("c","v","binding"));
        assertThrows(ResponseStatusException.class,()->google.access("bad","binding"));
        assertFalse(new GoogleMail("","","","","",transport).configured());
        when(transport.json(contains("messages/send"),anyString(),eq("t"))).thenReturn(json.readTree("{}"))
            .thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN));
        assertEquals("UNKNOWN",google.send("t","test@example.test","test").state());
        assertEquals("REJECTED",google.send("t","test@example.test","test").state());
    }
}
