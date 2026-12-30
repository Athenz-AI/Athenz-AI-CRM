package ai.athenz.crm.activity;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

final class Inputs {
    private static final Set<String> KINDS=Set.of("leads","accounts","contacts","deals");
    private Inputs() {}

    static ResponseStatusException error(HttpStatus status) { return new ResponseStatusException(status); }

    static void visible(JdbcClient db,String kind,UUID record) {
        if(!KINDS.contains(kind)||!db.sql("select field_record_visible(?,?,false)").param(kind).param(record).query(Boolean.class).single())
            throw error(HttpStatus.NOT_FOUND);
    }

    static String text(String value,int limit,boolean required) {
        String cleaned=value==null?"":value.strip();
        if(cleaned.length()>limit||(required&&cleaned.isEmpty())||cleaned.codePoints().anyMatch(c->
            Character.getType(c)==Character.SURROGATE||(Character.isISOControl(c)&&(required||"\n\r\t".indexOf(c)<0)))) throw error(HttpStatus.BAD_REQUEST);
        return cleaned;
    }

    static byte[] digest(Object... parts) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(Arrays.stream(parts).map(String::valueOf)
                .collect(Collectors.joining("\u0000")).getBytes(StandardCharsets.UTF_8));
        } catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static void same(byte[] stored,byte[] sent) {
        if(!MessageDigest.isEqual(stored,sent)) throw error(HttpStatus.CONFLICT);
    }
}
