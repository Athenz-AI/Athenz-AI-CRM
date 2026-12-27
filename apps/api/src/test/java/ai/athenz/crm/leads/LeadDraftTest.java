package ai.athenz.crm.leads;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LeadDraftTest {
    private LeadDraft draft(String email,String phone,String domain) {
        return new LeadDraft(" Example ","  ａｃｍｅ  Systems ",email,phone,domain,
            "REFERRAL","EMAIL"," Manual referral ","UNKNOWN");
    }

    @Test
    void preservesDisplayValuesAndNormalizesMatchKeys() {
        var input = draft("Alex@Example.TEST","+1 (202) 555-0100","Bücher.Example.").cleaned();
        assertThat(input.name()).isEqualTo("Example");
        assertThat(input.companyKey()).isEqualTo("acme systems");
        assertThat(input.email()).isEqualTo("Alex@Example.TEST");
        assertThat(input.emailKey()).isEqualTo("alex@example.test");
        assertThat(input.phoneKey()).isEqualTo("+12025550100");
        assertThat(input.domainKey()).isEqualTo("xn--bcher-kva.example");
        assertThat(input.provenance()).isEqualTo("Manual referral");
    }

    @Test
    void preservesLineBreaksInSourceDetails() {
        var input = new LeadDraft("Lead","","","","","OTHER","WEB","Line one\nLine two","UNKNOWN").cleaned();
        assertThat(input.provenance()).contains("\n");
    }

    @ParameterizedTest @NullAndEmptySource
    void supportsLeadsWithNoContactDetails(String contact) {
        var input = draft(contact,contact,contact).cleaned();
        assertThat(input.emailKey()).isEmpty();
        assertThat(input.phoneKey()).isEmpty();
        assertThat(input.domainKey()).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings={"@example.test","a..b@example.test","foo@host","a@a..test","x@y@example.test"})
    void rejectsBadEmail(String value) {
        assertThatThrownBy(() -> draft(value,"","").cleaned().emailKey())
            .isInstanceOfSatisfying(InvalidLead.class, error -> assertThat(error.field).isEqualTo("email"));
    }

    @ParameterizedTest @ValueSource(strings={"555-0100","+00000000","+1234x567","+999999999999999999","١٢٣"})
    void requiresAnInternationalPhone(String value) {
        assertThatThrownBy(() -> draft("",value,"").cleaned().phoneKey())
            .isInstanceOfSatisfying(InvalidLead.class, error -> assertThat(error.field).isEqualTo("phone"));
    }

    @ParameterizedTest @ValueSource(strings={"https://example.test","example.test/path","example","example.test:443","example.test.."})
    void rejectsUrlsAndBadDomains(String value) {
        assertThatThrownBy(() -> draft("","",value).cleaned().domainKey())
            .isInstanceOfSatisfying(InvalidLead.class, error -> assertThat(error.field).isEqualTo("domain"));
    }

    @Test
    void rejectsMissingProvenanceUnsafeCharactersAndInvalidChoices() {
        assertThatThrownBy(() -> new LeadDraft(" ","","","","","OTHER","WEB","source","UNKNOWN").cleaned())
            .isInstanceOf(InvalidLead.class);
        assertThatThrownBy(() -> new LeadDraft("Lead","","","","","OTHER","WEB",null,"UNKNOWN").cleaned())
            .isInstanceOf(InvalidLead.class);
        assertThatThrownBy(() -> new LeadDraft("Lead","","","","","OTHER","WEB","raw\u0000value","UNKNOWN").cleaned())
            .isInstanceOf(InvalidLead.class);
        assertThatThrownBy(() -> new LeadDraft("Lead","","","","","OTHER","WEB","source","VERIFIED").cleaned())
            .isInstanceOf(InvalidLead.class);
    }
}
