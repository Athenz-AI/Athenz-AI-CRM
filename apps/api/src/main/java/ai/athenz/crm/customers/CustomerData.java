package ai.athenz.crm.customers;

import ai.athenz.crm.fields.FieldService.FieldValue;
import java.net.IDN;
import java.util.List;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

final class CustomerData {
    private static final Pattern EMAIL_LOCAL = Pattern.compile("[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}");

    record AccountDraft(String name,String domain,String industry,String location,String serviceFit,Boolean unassigned,List<FieldValue> customFields) {
        Map<String,Object> profile() { return account(name,domain,industry,location,serviceFit); }
    }
    record AccountEdit(String name,String domain,String industry,String location,String serviceFit,Long version,List<FieldValue> customFields) {
        Map<String,Object> profile() { return account(name,domain,industry,location,serviceFit); }
    }
    record ContactDraft(String name,String email,String phone,UUID accountId,String provenance,Boolean unassigned,List<FieldValue> customFields) {
        Map<String,Object> profile() { return contact(name,email,phone,accountId,provenance); }
    }
    record ContactEdit(String name,String email,String phone,UUID accountId,String provenance,Long version,List<FieldValue> customFields) {
        Map<String,Object> profile() { return contact(name,email,phone,accountId,provenance); }
    }
    record RecordArchive(Long version) {}
    record CustomerCreated(UUID id) {}

    record ContactCandidate(UUID id,String kind,String name,String detail,String reason) {}

    interface View {
        UUID id();
        OffsetDateTime createdAt();
        long version();
        OffsetDateTime archivedAt();
        default UUID accountId() { return null; }
    }
    record AccountView(UUID id,String name,String domain,String industry,String location,String serviceFit,
                       UUID ownerId,long version,OffsetDateTime createdAt,OffsetDateTime archivedAt) implements View {}
    record ContactView(UUID id,String name,String email,String phone,UUID accountId,String provenance,
                       UUID ownerId,long version,OffsetDateTime createdAt,OffsetDateTime archivedAt,boolean optedOut) implements View {}

    static final class InvalidCustomer extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final String field;
        InvalidCustomer(String field,String message) {
            super(message);
            this.field = field;
        }
    }

    private CustomerData() {}

    private static Map<String,Object> account(String name,String domain,String industry,String location,String serviceFit) {
        String cleanedDomain = input("domain",domain,254,false);
        Map<String,Object> fields = new LinkedHashMap<>();
        fields.put("name",input("name",name,120,true));
        fields.put("domain",cleanedDomain);
        fields.put("domain_key",domainKey("domain",cleanedDomain));
        fields.put("industry",input("industry",industry,120,false));
        fields.put("location",input("location",location,160,false));
        fields.put("service_fit",input("serviceFit",serviceFit,500,false));
        return fields;
    }

    private static Map<String,Object> contact(String name,String email,String phone,UUID accountId,String provenance) {
        String cleanedEmail = input("email",email,254,false);
        String cleanedPhone = input("phone",phone,40,false);
        Map<String,Object> fields = new LinkedHashMap<>();
        fields.put("name",input("name",name,120,true));
        fields.put("email",cleanedEmail);
        fields.put("email_key",emailKey(cleanedEmail));
        fields.put("phone",cleanedPhone);
        fields.put("phone_key",phoneKey(cleanedPhone));
        fields.put("account_id",accountId);
        fields.put("provenance",input("provenance",provenance,500,true));
        return fields;
    }

    private static String input(String field,String value,int limit,boolean required) {
        if (value == null) value = "";
        if (value.length()>limit || value.codePoints().anyMatch(c -> unsupported(field,c))) {
            throw new InvalidCustomer(field,"Use plain text up to " + limit + " characters.");
        }
        String stripped = value.strip();
        if (stripped.isEmpty() && required) throw new InvalidCustomer(field,"This field is required.");
        return stripped;
    }

    private static boolean unsupported(String field,int codePoint) {
        if (Character.getType(codePoint)==Character.SURROGATE) return true;
        if (!Character.isISOControl(codePoint)) return false;
        return !field.equals("provenance") || "\n\r\t".indexOf(codePoint)<0;
    }

    private static String emailKey(String email) {
        if (email.isEmpty()) return "";
        int at = email.lastIndexOf('@');
        String local = at < 0 ? "" : email.substring(0,at);
        if (!EMAIL_LOCAL.matcher(local).matches() || local.startsWith(".") || local.endsWith(".") || local.contains("..")) {
            throw new InvalidCustomer("email","Enter a valid email address.");
        }
        if (at==email.length()-1) throw new InvalidCustomer("email","Enter a valid email address.");
        String result = local.toLowerCase(Locale.ROOT)+"@"+domainKey("email",email.substring(at+1));
        if (result.length()>254) throw new InvalidCustomer("email","Enter a valid email address.");
        return result;
    }

    private static String phoneKey(String phone) {
        if (phone.isEmpty()) return "";
        String digits = phone.replaceAll("[ ().-]","");
        if (!digits.matches("\\+[1-9][0-9]{7,14}")) {
            throw new InvalidCustomer("phone","Enter an international number with a leading + and country code.");
        }
        return digits;
    }

    private static String domainKey(String field,String domain) {
        if (domain.isEmpty()) return "";
        try {
            String ascii = IDN.toASCII(domain,IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            if (ascii.endsWith(".")) ascii = ascii.substring(0,ascii.length()-1);
            if (ascii.length()>253 || !ascii.contains(".")) throw new IllegalArgumentException();
            return ascii;
        } catch (IllegalArgumentException invalid) {
            throw new InvalidCustomer(field,"Enter a valid domain without a scheme or path.");
        }
    }
}
