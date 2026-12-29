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
class GoogleMail {
    static final String SEND="https://www.googleapis.com/auth/gmail.send";
    private final String client, secret, redirect, sender;
    private final byte[] vault;
    private final GoogleTransport transport;
    record Receipt(String state,String id) {}

    GoogleMail(@Value("${crm.gmail.id:}") String client,@Value("${crm.gmail.secret:}") String secret,
               @Value("${crm.gmail.sender:}") String sender,@Value("${crm.gmail.key:}") String key,
               @Value("${APP_ORIGIN}") String origin,GoogleTransport transport) {
        this.client=client; this.secret=secret; this.sender=sender; this.transport=transport;
        redirect=origin+"/v1/gmail/callback";
        vault=key.isBlank()?null:HexFormat.of().parseHex(key);
    }

    boolean configured() {
        return vault!=null&&!client.isBlank()&&!secret.isBlank()&&!sender.isBlank();
    }
    String sender(){ return sender; }

    static String form(Map<String,String> values) {
        return values.entrySet().stream().map(e->e.getKey()+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
    }

    String authorization(String state,String verifier) throws Exception {
        String challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        return "https://accounts.google.com/o/oauth2/v2/auth?"+form(Map.of(
            "client_id",client,"response_type","code","redirect_uri",redirect,"state",state,
            "scope","openid email "+SEND,"access_type","offline","prompt","consent","login_hint",sender,
            "code_challenge",challenge,"code_challenge_method","S256"));
    }

    private JsonNode token(Map<String,String> values) {
        var body=new HashMap<>(values);
        body.put("client_id",client); body.put("client_secret",secret);
        var result=transport.json("https://oauth2.googleapis.com/token",form(body),null);
        if(result.path("access_token").asString("").isBlank()) throw denied();
        return result;
    }

    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN);}
    String exchange(String code,String verifier,String binding) {
        var grant=token(Map.of("code",code,"code_verifier",verifier,"redirect_uri",redirect,"grant_type","authorization_code"));
        String refresh=grant.path("refresh_token").asString("");
        if(refresh.isBlank()||!Arrays.asList(grant.path("scope").asString("").split(" ")).contains(SEND)) throw denied();
        var info=transport.json("https://openidconnect.googleapis.com/v1/userinfo",null,grant.get("access_token").asString());
        if(!info.path("email_verified").asBoolean(false)||!sender.equalsIgnoreCase(info.path("email").asString(""))) throw denied();
        try {
            var envelope=new JWEObject(new JWEHeader(JWEAlgorithm.DIR,EncryptionMethod.A256GCM),new Payload(binding+"|"+sender+"|"+refresh));
            envelope.encrypt(new DirectEncrypter(vault));
            return envelope.serialize();
        } catch(JOSEException e){throw denied();}
    }
    String access(String encrypted,String binding) {
        String value;
        try {
            var envelope=JWEObject.parse(encrypted);
            envelope.decrypt(new DirectDecrypter(vault));
            value=envelope.getPayload().toString();
        }catch(JOSEException|java.text.ParseException e){throw denied();}
        String prefix=binding+"|"+sender+"|";
        if(!value.startsWith(prefix))throw denied();
        return token(Map.of("grant_type","refresh_token","refresh_token",value.substring(prefix.length()))).get("access_token").asString();
    }
    Receipt send(String access,String recipient,String draft) {
        String mime="From: "+sender+"\r\nTo: "+recipient+"\r\nSubject: ATHENZ Studio follow-up\r\nMIME-Version: 1.0\r\n"
            +"Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n"
            +Base64.getMimeEncoder().encodeToString(draft.getBytes(StandardCharsets.UTF_8));
        String raw=Base64.getUrlEncoder().withoutPadding().encodeToString(mime.getBytes(StandardCharsets.US_ASCII));
        try {
            String id=transport.json("https://gmail.googleapis.com/gmail/v1/users/me/messages/send",
                "{\"raw\":\""+raw+"\"}",access).path("id").asString("");
            return id.isBlank()?new Receipt("UNKNOWN",""):new Receipt("ACCEPTED",id);
        } catch(ResponseStatusException failure){
            return new Receipt(failure.getStatusCode().is4xxClientError()?"REJECTED":"UNKNOWN","");
        }
    }
}
