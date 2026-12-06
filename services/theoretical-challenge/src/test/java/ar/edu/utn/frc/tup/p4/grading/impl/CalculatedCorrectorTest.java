package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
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
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;

/**
 * HU38 (#3098, #3074): calculada de respuesta libre. El criterion llega como lo arma
 * GradingService: la clave guardada mas el sorteo del intento en {@code values}.
 */
class CalculatedCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** b = 7, h = 3: el alumno vio esos valores, el resultado es 21. */
    private static final JsonNode AREA_7_BY_3 = json("""
            {"formula": "b * h", "tolerance": 0.5, "values": {"b": 7, "h": 3}}
            """);

    private final NumericCorrector numeric = spy(new NumericCorrector());

    private final CalculatedCorrector corrector = new CalculatedCorrector(numeric, new Exp4jFormulaEvaluator());

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode answer(final String value) {
        return json("{\"value\": " + value + "}");
    }

    @Test
    @DisplayName("supportedType es CALCULATED")
    void supportedTypeIsCalculated() {
        assertThat(corrector.supportedType()).isEqualTo(ItemType.CALCULATED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"21", "21.5", "20.5", "21.0"})
    @DisplayName("HU38: dentro del margen de error del resultado del sorteo, acierta")
    void insideTheToleranceIsRight(final String value) {
        assertThat(corrector.score(AREA_7_BY_3, answer(value))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"21.51", "20.49", "0", "-21"})
    @DisplayName("HU38: fuera del margen de error, no acierta")
    void outsideTheToleranceIsWrong(final String value) {
        assertThat(corrector.score(AREA_7_BY_3, answer(value))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU38 (#3074): el margen de error lo aplica el corrector de numerica de HU37, no una copia")
    void theToleranceIsDelegatedToNumeric() {
        corrector.score(AREA_7_BY_3, answer("21"));

        verify(numeric).score(any(), any());
    }

    @Test
    @DisplayName("HU38-CA3: el resultado sale de los valores del sorteo, no de otro sorteo")
    void theExpectedValueComesFromTheDraw() {
        final JsonNode otherDraw = json("{\"formula\": \"b * h\", \"tolerance\": 0, \"values\": {\"b\": 2, \"h\": 5}}");

        assertThat(corrector.score(otherDraw, answer("10"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(otherDraw, answer("21"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU38: con margen 0, el ruido de punto flotante no hace fallar una respuesta exacta (0.1 * 3 = 0.3)")
    void floatingPointNoiseDoesNotBreakAnExactAnswer() {
        final JsonNode criterion = json("{\"formula\": \"x * 3\", \"tolerance\": 0, \"values\": {\"x\": 0.1}}");

        assertThat(corrector.score(criterion, answer("0.3"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU38 review: con division periodica y margen razonable, respuestas con distinta cantidad de decimales aciertan")
    void periodicDivisionAcceptsVaryingPrecision() {
        final JsonNode criterion = json("{\"formula\": \"a / b\", \"tolerance\": 0.01, \"values\": {\"a\": 10, \"b\": 3}}");

        assertThat(corrector.score(criterion, answer("3.33"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("3.333333"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("3.3333333"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU38 review: con margen 0, una respuesta con alta precision matematica acierta sin truncarse a 6 decimales")
    void toleranceZeroDoesNotForceArbitrarySixDecimals() {
        final JsonNode criterion = json("{\"formula\": \"a / b\", \"tolerance\": 0, \"values\": {\"a\": 10, \"b\": 3}}");

        assertThat(corrector.score(criterion, answer("3.333333333"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"formula\": \"b * h\", \"tolerance\": 0.5}",
            "{\"formula\": \"b * h\", \"tolerance\": 0.5, \"values\": {\"b\": 7}}",
            "{\"formula\": \"a / b\", \"tolerance\": 0.5, \"values\": {\"a\": 1, \"b\": 0}}",
            "{\"tolerance\": 0.5, \"values\": {\"b\": 7, \"h\": 3}}",
            "[]"})
    @DisplayName("HU32-CA8: sin sorteo, con un valor faltante o sin numero, da 0 y nunca lanza")
    void aBrokenCriterionScoresZero(final String criterion) {
        assertThat(corrector.score(json(criterion), answer("21"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU32-CA8: una respuesta ausente o mal formada da 0")
    void aMissingOrMalformedAnswerScoresZero() {
        assertThat(corrector.score(AREA_7_BY_3, MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(AREA_7_BY_3, json("{\"value\": \"21\"}"))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(AREA_7_BY_3, null)).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
