package ar.edu.utn.frc.tup.p4.grading;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ScoringRuleTest {

    private static JsonNode criterion(final String floor) {
        return JsonMapper.builder().build().readTree("{\"scoring\":{\"floor\":" + floor + "}}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-100.9", "-0.9"})
    void TIP08_rejectsFractionalFloorsOnWrite(final String floor) {
        assertThat(ScoringRule.hasValidFloor(criterion(floor))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-100", "-100.0", "0", "0.0"})
    void TIP08_acceptsWholeFloorsOnWrite(final String floor) {
        assertThat(ScoringRule.hasValidFloor(criterion(floor))).isTrue();
    }

    // Revision PR #187: lo guardado antes de TIP-08 (por ejemplo -100.0) se sigue corrigiendo igual que en develop.
    @ParameterizedTest
    @ValueSource(strings = {"-100", "-100.0"})
    void TIP08_readsLegacyStoredFloorsAsBefore(final String floor) {
        assertThat(ScoringRule.floorOf(criterion(floor))).isEqualByComparingTo(BigDecimal.ONE.negate());
    }
}
