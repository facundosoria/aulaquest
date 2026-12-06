package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Recovery must not coerce malformed constraints into a permissive legacy value. */
class PracticalRequiredMinimumsWireTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void absentLegacyBooleanAndExplicitMinimumConstraintsRemainDistinct() {
        assertThat(mapper.readValue("{}", PracticalCorrectionResponse.class).minimumsMet()).isNull();
        assertThat(mapper.readValue("{\"required_minimums_met\":false}", PracticalCorrectionResponse.class).minimumsMet()).isFalse();
        assertThat(mapper.readValue("{\"required_minimums_met\":true}", PracticalCorrectionResponse.class).minimumsMet()).isTrue();
    }

    @Test
    void explicitNullStringsNumbersAndStructuredValuesCannotBecomeValidConstraints() {
        for (String value : List.of("null", "\"false\"", "0", "1", "[]", "{}")) {
            assertThatThrownBy(() -> mapper.readValue("{\"required_minimums_met\":" + value + "}", PracticalCorrectionResponse.class))
                    .isInstanceOf(RuntimeException.class);
        }
    }
}
