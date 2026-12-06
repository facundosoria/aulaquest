package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HU41 - Correccion de numerica (#3085, #3090).
 *
 * <p>El margen es cerrado: {@code |valor - esperado| <= margen}. Los dos
 * limites aciertan y lo que queda apenas afuera no. Los valores se escriben como
 * texto JSON y no como {@code double} de Java, para que el limite que se prueba
 * sea exactamente el que figura en el test.</p>
 */
class NumericCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String CRITERION = "{\"expected_value\":10,\"tolerance\":0.5}";

    private final NumericCorrector corrector = new NumericCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode value(final String number) {
        return MAPPER.readTree("{\"value\":" + number + "}");
    }

    @Test
    @DisplayName("supportedType is NUMERIC")
    void supportedType_isNumeric() {
        assertEquals(ItemType.NUMERIC, corrector.supportedType());
    }

    @Test
    @DisplayName("BDD 2 - 10.3 against 10 +/- 0.5 scores 1")
    void score_bdd2ValueWithinToleranceScoresOne() {
        assertThat(corrector.score(json(CRITERION), value("10.3"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "10, 1",
        "9.5, 1",
        "10.5, 1",
        "9.50, 1",
        "10.500, 1",
        "9.49, 0",
        "10.51, 0",
        "9.4999, 0",
        "10.5001, 0",
        "15, 0",
        "-10, 0"
    })
    @DisplayName("Both limits of the tolerance are inclusive and anything past them is not")
    void score_limitsAreInclusiveAndPastThemExclusive(final String given, final int expected) {
        assertThat(corrector.score(json(CRITERION), value(given))).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @Test
    @DisplayName("A limit that is not exact in binary floating point is still inclusive: 0.4 against 0.3 +/- 0.1")
    void score_limitNotExactInBinaryIsStillInclusive() {
        JsonNode criterion = json("{\"expected_value\":0.3,\"tolerance\":0.1}");

        assertThat(corrector.score(criterion, value("0.4"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, value("0.2"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"10, 1", "10.0, 1", "10.001, 0", "9.999, 0"})
    @DisplayName("A zero tolerance only accepts the exact value")
    void score_zeroToleranceOnlyAcceptsTheExactValue(final String given, final int expected) {
        JsonNode criterion = json("{\"expected_value\":10,\"tolerance\":0}");

        assertThat(corrector.score(criterion, value(given))).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"-5.5, 1", "-4.5, 1", "-5, 1", "-5.51, 0", "-4.4, 0", "5, 0"})
    @DisplayName("Negative expected values use the same inclusive margin")
    void score_negativeExpectedValueUsesTheSameMargin(final String given, final int expected) {
        JsonNode criterion = json("{\"expected_value\":-5,\"tolerance\":0.5}");

        assertThat(corrector.score(criterion, value(given))).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @Test
    @DisplayName("expected_value, as the shared front sends it, is accepted")
    void score_acceptsSnakeCaseExpectedValue() {
        JsonNode criterion = json("{\"expected_value\":10,\"tolerance\":0.5}");

        assertThat(corrector.score(criterion, value("10.5"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("An unanswered question scores 0 without throwing")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json(CRITERION), null)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"value\":\"10\"}", "{\"value\":null}", "{\"value\":[10]}", "[10]", "10"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing, even a number sent as text")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json(CRITERION), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
