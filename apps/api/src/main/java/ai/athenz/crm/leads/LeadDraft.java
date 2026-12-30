package ai.athenz.crm.leads;

import ai.athenz.crm.fields.FieldService.FieldValue;
import java.net.IDN;
import java.util.List;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

record LeadDraft(String name, String company, String email, String phone, String domain,
                 String source, String channel, String provenance, String permissionBasis, Boolean unassigned, List<FieldValue> customFields) {
    LeadDraft(String name,String company,String email,String phone,String domain,
              String source,String channel,String provenance,String permissionBasis) {
        this(name,company,email,phone,domain,source,channel,provenance,permissionBasis,null,null);
    }
    private static final Pattern EMAIL_LOCAL = Pattern.compile("[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}");
    private static final Set<String> SOURCES = Set.of("REFERRAL","WEBSITE","EVENT","OUTBOUND","OTHER");
    private static final Set<String> CHANNELS = Set.of("EMAIL","PHONE","WEB","IN_PERSON","OTHER");
    private static final Set<String> PERMISSIONS =
        Set.of("UNKNOWN","CONSENT_RECORDED","OTHER_BASIS_RECORDED","DO_NOT_CONTACT");

    LeadDraft cleaned() {
        LeadDraft identity = cleanedIdentity();
        return new LeadDraft(identity.name,identity.company,identity.email,identity.phone,identity.domain,
            option("source",source,SOURCES),option("channel",channel,CHANNELS),
            input("provenance",provenance,500,true),option("permissionBasis",permissionBasis,PERMISSIONS),unassigned,customFields);
    }

    LeadDraft cleanedIdentity() {
        return new LeadDraft(
            input("name",name,120,true),input("company",company,160,false),
            input("email",email,254,false),input("phone",phone,40,false),
            input("domain",domain,254,false),source,channel,provenance,permissionBasis,unassigned,customFields
        );
    }

    String companyKey() {
        String key = Normalizer.normalize(company,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("(?U)\\s+"," ").strip();
        if (key.length()>320) throw new InvalidLead("company","Enter a shorter company name.");
        return key;
    }

    String emailKey() {
        if (email.isEmpty()) return "";
        int at = email.lastIndexOf('@');
        String local = at < 0 ? "" : email.substring(0,at);
        if (!EMAIL_LOCAL.matcher(local).matches() || local.startsWith(".") || local.endsWith(".") || local.contains("..")) {
            throw new InvalidLead("email","Enter a valid email address.");
        }
        String result = local.toLowerCase(Locale.ROOT) + "@" + normalizeDomain("email",email.substring(at+1));
        if (result.length()>254) throw new InvalidLead("email","Enter a valid email address.");
        return result;
    }

    String phoneKey() {
        if (phone.isEmpty()) return "";
        String digits = phone.replaceAll("[ ().-]","");
        if (!digits.matches("\\+[1-9][0-9]{7,14}")) {
            throw new InvalidLead("phone","Enter an international number with a leading + and country code.");
        }
        return digits;
    }

    String domainKey() {
        return domain.isEmpty() ? "" : normalizeDomain("domain",domain);
    }

    private static String normalizeDomain(String field, String original) {
        try {
            String ascii = IDN.toASCII(original,IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            if (ascii.endsWith(".")) ascii = ascii.substring(0,ascii.length()-1);
            if (ascii.length()>253 || !ascii.contains(".")) throw new IllegalArgumentException();
            return ascii;
        } catch (IllegalArgumentException invalid) {
            throw new InvalidLead(field,"Enter a valid domain without a scheme or path.");
        }
    }

    private static String input(String field, String value, int limit, boolean required) {
        if (value == null) value = "";
        if (value.length()>limit || value.codePoints().anyMatch(c -> unsupported(field,c))) {
            throw new InvalidLead(field,"Use plain text up to " + limit + " characters.");
        }
        String stripped = value.strip();
        if (stripped.isEmpty() && required) throw new InvalidLead(field,"This field is required.");
        return stripped;
    }

    private static boolean unsupported(String field,int codePoint) {
        if (Character.getType(codePoint)==Character.SURROGATE) return true;
        if (!Character.isISOControl(codePoint)) return false;
        return !field.equals("provenance") || "\n\r\t".indexOf(codePoint)<0;
    }

    private static String option(String field,String value,Set<String> choices) {
        if (value == null || !choices.contains(value)) throw new InvalidLead(field,"Select a supported value.");
        return value;
    }

    static String permission(String value) { return option("permissionBasis",value,PERMISSIONS); }

    static String evidence(String value) {
        String cleaned = input("evidence",value,500,true);
        if (cleaned.length()<8) throw new InvalidLead("evidence","Describe the source and date in at least 8 characters.");
        return cleaned;
    }

    String fingerprintInput() {
        String input = String.join("\u0000",name,company,email,phone,domain,source,channel,provenance,permissionBasis);
        return Boolean.TRUE.equals(unassigned) ? input + "\u0000unassigned" : input;
    }
}
