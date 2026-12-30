package ai.athenz.crm.fields;

import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class FieldService {
    record FieldDraft(String name,String type,Boolean required,List<String> options) {}
    record FieldEdit(String name,String type,Boolean required,List<String> options,Long version) {}
    public record FieldView(UUID id,String name,String type,boolean required,List<String> options,long version) {}
    public record FieldValue(UUID fieldId,Long version,String value) {}
    private record Receipt(UUID id,byte[] fingerprint) {}
    private static final Set<String> KINDS = Set.of("leads","accounts","contacts","deals");
    private static final Set<String> TYPES = Set.of("TEXT","NUMBER","DATE","BOOLEAN","CHOICE");
    private static final int MAX_FIELDS = 20;
    private final WorkspaceService workspaces;
    private final JdbcClient db;

    FieldService(WorkspaceService workspaces,JdbcClient db) {
        this.workspaces = workspaces;
        this.db = db;
    }

    private void authorize(Principal actor,UUID tenant,String kind,UUID requestId) {
        var role = workspaces.scopeWorkspace(actor,tenant,requestId!=null);
        if (!role.canAccessLeads() || (requestId!=null && !role.managesTeam())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!KINDS.contains(kind)) throw missing();
        if (requestId!=null) {
            db.sql("select set_config('crm.request',?,true)").param(requestId.toString()).query(String.class).single();
        }
    }

    public List<FieldView> list(Principal actor,UUID tenant,String kind) {
        authorize(actor,tenant,kind,null);
        return definitions(tenant,kind);
    }

    private List<FieldView> definitions(UUID tenant,String kind) {
        return db.sql("""
            select id,name,field_type,required,options,version from custom_fields
            where tenant_id=:tenant and kind=:kind order by lower(name),id
            """).param("tenant",tenant).param("kind",kind)
            .query((rs,n) -> new FieldView(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("field_type"),
                rs.getBoolean("required"),List.of((String[])rs.getArray("options").getArray()),rs.getLong("version"))).list();
    }

    private FieldView definition(UUID tenant,String kind,UUID id) {
        return definitions(tenant,kind).stream().filter(field -> field.id().equals(id)).findFirst().orElseThrow(FieldService::missing);
    }

    public FieldView create(Principal actor,UUID tenant,String kind,FieldDraft input,UUID key,UUID requestId) {
        authorize(actor,tenant,kind,requestId);
        FieldDraft field = validated(input);
        byte[] digest = fingerprint(kind,field);
        var prior = db.sql("""
            select id,fingerprint from custom_fields
            where tenant_id=:tenant and created_by=actor_id() and request_key=:key
            """).param("tenant",tenant).param("key",key).query(Receipt.class).optional();
        if (prior.isPresent()) {
            if (!MessageDigest.isEqual(prior.get().fingerprint(),digest)) throw conflict();
            return definition(tenant,kind,prior.get().id());
        }
        if (definitions(tenant,kind).size()>=MAX_FIELDS) throw conflict();
        UUID id = db.sql("""
            insert into custom_fields(tenant_id,kind,name,field_type,required,options,created_by,request_key,fingerprint)
            values (:tenant,:kind,:name,:type,:required,string_to_array(:options,chr(31)),actor_id(),:key,:digest)
            returning id
            """).param("tenant",tenant).param("kind",kind).param("name",field.name()).param("type",field.type())
            .param("required",field.required()).param("options",String.join("\u001f",field.options()))
            .param("key",key).param("digest",digest).query(UUID.class).single();
        return definition(tenant,kind,id);
    }

    public FieldView edit(Principal actor,UUID tenant,String kind,UUID id,FieldEdit input,UUID requestId) {
        authorize(actor,tenant,kind,requestId);
        FieldView existing = definition(tenant,kind,id);
        if (input.version()==null || input.version()<1) throw invalid();
        if (existing.version()!=input.version()) throw conflict();
        FieldDraft field = validated(new FieldDraft(input.name(),input.type(),input.required(),input.options()));
        if (!existing.type().equals(field.type())) throw conflict();
        List<String> removed = existing.options().stream().filter(option -> !field.options().contains(option)).toList();
        if (!removed.isEmpty() && db.sql("""
            select exists(select from custom_values where tenant_id=:tenant and kind=:kind and field_id=:field and value in (:removed))
            """).param("tenant",tenant).param("kind",kind).param("field",id).param("removed",removed).query(Boolean.class).single()) {
            throw conflict();
        }
        int changed = db.sql("""
            update custom_fields set name=:name,required=:required,options=string_to_array(:options,chr(31)),version=version+1
            where tenant_id=:tenant and kind=:kind and id=:id and version=:version
            """).param("tenant",tenant).param("kind",kind).param("id",id).param("name",field.name())
            .param("required",field.required()).param("options",String.join("\u001f",field.options()))
            .param("version",input.version()).update();
        if (changed!=1) throw conflict();
        return definition(tenant,kind,id);
    }

    public List<FieldValue> values(Principal actor,UUID tenant,String kind,UUID record) {
        authorize(actor,tenant,kind,null);
        if (!db.sql("select field_record_visible(?,?,false)").param(kind).param(record).query(Boolean.class).single()) throw missing();
        return stored(tenant,kind,record);
    }

    private List<FieldValue> stored(UUID tenant,String kind,UUID record) {
        return db.sql("""
            select v.field_id,f.version,v.value from custom_values v join custom_fields f
              on f.tenant_id=v.tenant_id and f.kind=v.kind and f.id=v.field_id
            where v.tenant_id=:tenant and v.kind=:kind and v.record_id=:record order by v.field_id
            """).param("tenant",tenant).param("kind",kind).param("record",record).query(FieldValue.class).list();
    }

    // Called only in the scoped record write transaction, after its optimistic check and audit setup.
    @Transactional(propagation=Propagation.MANDATORY)
    public void save(UUID tenant,String kind,UUID record,List<FieldValue> input) {
        List<FieldView> fields = definitions(tenant,kind);
        if (fields.isEmpty() && (input==null || input.isEmpty())) return;
        List<FieldValue> previous = stored(tenant,kind,record);
        Map<UUID,FieldValue> desired = new HashMap<>();
        for (var value:checked(input==null ? previous : input)) desired.put(value.fieldId(),value);
        if (!fields.stream().map(FieldView::id).toList().containsAll(desired.keySet())) throw missing();
        for (var field:fields) {
            FieldValue value = desired.get(field.id());
            if (value==null) {
                if (field.required()) throw invalid();
            } else {
                if (field.version()!=value.version()) throw conflict();
                validateValue(field,value.value());
            }
        }
        for (var old:previous) {
            if (!desired.containsKey(old.fieldId())) {
                db.sql("delete from custom_values where tenant_id=? and kind=? and record_id=? and field_id=?")
                    .param(tenant).param(kind).param(record).param(old.fieldId()).update();
            }
        }
        for (var value:desired.values()) {
            if (previous.contains(value)) continue;
            db.sql("""
                insert into custom_values(tenant_id,kind,record_id,field_id,value)
                values (?,?,?,?,?) on conflict(tenant_id,kind,record_id,field_id) do update set value=excluded.value
                """).param(tenant).param(kind).param(record).param(value.fieldId()).param(value.value()).update();
        }
    }

    /** The rules of save() without a database or an exception, for import checks. */
    public static boolean accepts(List<FieldView> definitions,List<FieldValue> input) {
        try {
            Map<UUID,FieldValue> given = new HashMap<>();
            for (var value:checked(input)) given.put(value.fieldId(),value);
            for (var field:definitions) {
                var value = given.get(field.id());
                if (value==null && field.required()) return false;
                if (value!=null) validateValue(field,value.value());
            }
            return true;
        } catch (ResponseStatusException invalid) {
            return false;
        }
    }

    private static List<FieldValue> checked(List<FieldValue> input) {
        if (input.size()>MAX_FIELDS) throw invalid();
        var ids = new HashSet<UUID>();
        for (var entry:input) {
            if (entry==null || entry.fieldId()==null || !ids.add(entry.fieldId()) ||
                entry.version()==null || entry.version()<1 || !plain(entry.value(),500)) throw invalid();
        }
        return input;
    }

    // No suffix preserves all receipts issued before custom fields were enabled.
    public static String fingerprintSuffix(List<FieldValue> input) {
        if (input==null || input.isEmpty()) return "";
        StringBuilder suffix = new StringBuilder("\u0000custom");
        checked(input).stream().sorted(Comparator.comparing(FieldValue::fieldId)).forEach(value ->
            suffix.append('\0').append(value.fieldId()).append('\0').append(value.version()).append('\0').append(value.value()));
        return suffix.toString();
    }

    private static byte[] fingerprint(String kind,FieldDraft field) {
        String text = String.join("\u0000",kind,field.name(),field.type(),field.required().toString(),
            String.join("\u001f",field.options()));
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static FieldDraft validated(FieldDraft draft) {
        if (!plain(draft.name(),80) || draft.type()==null || !TYPES.contains(draft.type()) || draft.required()==null ||
                draft.options()==null || draft.options().size()>30 || draft.type().equals("CHOICE")==draft.options().isEmpty()) {
            throw invalid();
        }
        if (draft.options().stream().anyMatch(option -> !plain(option,80))) throw invalid();
        List<String> options = draft.options().stream().map(String::strip).toList();
        if (new HashSet<>(options).size()!=options.size()) throw invalid();
        return new FieldDraft(draft.name().strip(),draft.type(),draft.required(),options);
    }

    private static boolean plain(String text,int max) {
        return text!=null && !text.isBlank() && text.length()<=max &&
            text.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.SURROGATE);
    }

    private static void validateValue(FieldView field,String value) {
        boolean valid = switch (field.type()) {
            case "TEXT" -> true;
            case "NUMBER" -> value.matches("-?[0-9]{1,18}(\\.[0-9]{1,8})?");
            case "BOOLEAN" -> value.equals("true") || value.equals("false");
            case "DATE" -> date(value);
            case "CHOICE" -> field.options().contains(value);
            default -> false;
        };
        if (!valid) throw invalid();
    }

    private static boolean date(String value) {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        try {
            return LocalDate.parse(value).getYear()>0;
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
