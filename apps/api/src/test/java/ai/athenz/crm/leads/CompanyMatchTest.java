package ai.athenz.crm.leads;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CompanyMatchTest {
    @ParameterizedTest
    @CsvSource({
        "example studio, example studios, true",
        "example studios, example studio, true",
        "example studio, example stadio, true",
        "example studio, example stduio, true",
        "example studio, example studio, false",
        "example studio, example stadiox, false",
        "example studio, unrelated group, false",
        "example studio, example consulting group, false",
        "short, shorts, false",
        "example 😀, example 😃, true"
    })
    void matchesSingleEditsAndAdjacentTranspositions(String original,String candidate,boolean expected) {
        assertThat(CompanyMatch.nearby(original,candidate)).isEqualTo(expected);
    }
}
