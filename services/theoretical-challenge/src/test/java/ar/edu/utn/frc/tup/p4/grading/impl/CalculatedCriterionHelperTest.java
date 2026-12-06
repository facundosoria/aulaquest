package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU38: {@link CalculatedCriterionHelper#expectedValue} recomputes the formula from the attempt's
 * stored draw. A corrector must never throw (HU32-CA8), so every unusable input becomes an empty result.
 */
@DisplayName("CalculatedCriterionHelper: expected value from the stored draw")
class CalculatedCriterionHelperTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();

    private Optional<java.math.BigDecimal> expected(final String criterion) {
        final JsonNode node = MAPPER.readTree(criterion);
        return CalculatedCriterionHelper.expectedValue(node, evaluator);
    }

    @Test
    @DisplayName("evaluates the formula with the drawn values")
    void expectedValue_usesDrawnValues() {
        assertThat(expected("{\"formula\":\"b * h\",\"values\":{\"b\":7,\"h\":3}}"))
                .hasValueSatisfying(value -> assertThat(value).isEqualByComparingTo("21"));
    }

    @Test
    @DisplayName("ignores non numeric values in the draw instead of failing")
    void expectedValue_skipsNonNumericValues() {
        assertThat(expected("{\"formula\":\"a + 1\",\"values\":{\"a\":2,\"junk\":\"x\"}}"))
                .hasValueSatisfying(value -> assertThat(value).isEqualByComparingTo("3"));
    }

    @Test
    @DisplayName("is empty when the formula or the draw is missing or has the wrong type")
    void expectedValue_missingParts_isEmpty() {
        assertThat(expected("{\"values\":{\"a\":1}}")).isEmpty();
        assertThat(expected("{\"formula\":\"a\"}")).isEmpty();
        assertThat(expected("{\"formula\":5,\"values\":{\"a\":1}}")).isEmpty();
        assertThat(expected("{\"formula\":\"a\",\"values\":[1]}")).isEmpty();
    }

    @Test
    @DisplayName("is empty when a variable of the formula has no drawn value")
    void expectedValue_undrawnVariable_isEmpty() {
        assertThat(expected("{\"formula\":\"a + b\",\"values\":{\"a\":1}}")).isEmpty();
    }

    @Test
    @DisplayName("is empty when the formula does not produce a number")
    void expectedValue_divisionByZero_isEmpty() {
        assertThat(expected("{\"formula\":\"1 / a\",\"values\":{\"a\":0}}")).isEmpty();
    }
}
