package ai.athenz.crm.tenancy;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Signed list positions. A cursor works only for the person, workspace, list and filters it was issued for.
 * It stores the position itself, so archiving or editing the last row does not break the next page.
 * The key lives as long as the process, like the sessions that use it.
 */
@Component
public class Cursors {
    public static final String HEADER="X-Next-Cursor";
    public record Mark(OffsetDateTime at,UUID id) {}
    public record Page<T>(List<T> rows,String next) {
        public Page { rows=List.copyOf(rows); }
        public List<T> send(jakarta.servlet.http.HttpServletResponse response) {
            if(next!=null) response.setHeader(HEADER,next);
            return rows;
        }
    }
    private final byte[] key=new byte[32];

    Cursors() { new SecureRandom().nextBytes(key); }

    public String scope(Principal user,UUID tenant,Object... list) {
        return String.join("\u0000",user.issuer(),user.subject(),tenant.toString(),Arrays.deepToString(list));
    }

    /** Reads one row more than the page to learn whether another page exists. */
    public <T> Page<T> page(String scope,List<T> rows,int limit,Function<T,Mark> mark) {
        if(rows.size()<=limit) return new Page<>(rows,null);
        var visible=rows.subList(0,limit);
        return new Page<>(visible,issue(scope,mark.apply(visible.getLast())));
    }

    String issue(String scope,Mark mark) {
        var instant=mark.at.toInstant();
        byte[] position=ByteBuffer.allocate(28).putLong(instant.getEpochSecond()).putInt(instant.getNano())
            .putLong(mark.id.getMostSignificantBits()).putLong(mark.id.getLeastSignificantBits()).array();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(60).put(position).put(sign(scope,position)).array());
    }

    public Mark read(String scope,String cursor) {
        if(cursor==null) return null;
        try {
            byte[] data=Base64.getUrlDecoder().decode(cursor);
            if(data.length!=60||cursor.length()!=80||!MessageDigest.isEqual(sign(scope,Arrays.copyOf(data,28)),Arrays.copyOfRange(data,28,60)))
                throw new IllegalArgumentException();
            var position=ByteBuffer.wrap(data);
            var at=Instant.ofEpochSecond(position.getLong(),position.getInt()).atOffset(ZoneOffset.UTC);
            return new Mark(at,new UUID(position.getLong(),position.getLong()));
        } catch(IllegalArgumentException|DateTimeException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private byte[] sign(String scope,byte[] position) {
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            mac.update(position);
            return mac.doFinal(scope.getBytes(StandardCharsets.UTF_8));
        } catch(GeneralSecurityException impossible) { throw new IllegalStateException(impossible); }
    }
}
