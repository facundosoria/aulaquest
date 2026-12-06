package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FrontendKindJsonTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void serializesAndRoundTripsEveryKindUsingTheCurrentUppercaseEnumContract() throws Exception {
        for (FrontendKind kind : FrontendKind.values()) {
            String json = MAPPER.writeValueAsString(kind);
            assertThat(json).isEqualTo("\"" + kind.name() + "\"");
            assertThat(MAPPER.readValue(json, FrontendKind.class)).isEqualTo(kind);
        }
    }

    @Test
    void theLanguageCatalogRetainsItsLowercaseValues() {
        assertThat(FrontendKind.wireValues()).containsExactly("none", "angular", "typescript", "javascript", "static");
    }

    @Test
    void keepsAMissingOrNullFrontendKindAsNull() throws Exception {
        assertThat(MAPPER.readValue("{\"challenge_id\":\"c\"}", PracticalChallengeRequest.class)
                .getFrontendKind()).isNull();
        assertThat(MAPPER.readValue("{\"frontend_kind\":null}", PracticalChallengeRequest.class)
                .getFrontendKind()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"angular", "Angular", "svelte", " "})
    void rejectsValuesOutsideTheCurrentCreationEnumContract(String value) {
        assertThatThrownBy(() -> MAPPER.readValue("\"" + value + "\"", FrontendKind.class))
                .isInstanceOf(InvalidFormatException.class);
    }
}
