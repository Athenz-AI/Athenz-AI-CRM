package ai.athenz.crm.agents;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;


@Component
class GoogleTransport {
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper=new ObjectMapper();
    JsonNode json(String url,String body,String bearer) {
        var req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15));
        if(bearer!=null)req.header("Authorization","Bearer "+bearer);
        if(body!=null)req.header("Content-Type",bearer==null?"application/x-www-form-urlencoded":"application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body));
        try {
            var res=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()==200)return mapper.readTree(res.body());
            if(res.statusCode()>=400&&res.statusCode()<500)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.io.IOException|tools.jackson.core.JacksonException ignored){}
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
    }
}
