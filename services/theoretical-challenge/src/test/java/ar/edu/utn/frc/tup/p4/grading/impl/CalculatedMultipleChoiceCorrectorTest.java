package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU38 (#3099): la opcion elegida se compara contra el resultado de la formula con el
 * sorteo del intento, sobre las opciones que se le mostraron al alumno.
 */
class CalculatedMultipleChoiceCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** b = 7, h = 3: el correcto (21) quedo en la posicion 2 de las opciones de este intento. */
    private static final JsonNode AREA_7_BY_3 = MAPPER.readTree("""
            {"formula": "b * h", "values": {"b": 7, "h": 3}, "options": [12, 40.5, 21.00, 8]}
            """);

    private final CalculatedMultipleChoiceCorrector corrector =
            new CalculatedMultipleChoiceCorrector(new Exp4jFormulaEvaluator());

    private static JsonNode selected(final String index) {
        return MAPPER.readTree("{\"selected_index\": " + index + "}");
    }

    @Test
    @DisplayName("supportedType es CALCULATED_MULTIPLE_CHOICE")
    void supportedTypeIsCalculatedMultipleChoice() {
        assertThat(corrector.supportedType()).isEqualTo(ItemType.CALCULATED_MULTIPLE_CHOICE);
    }

    @Test
    @DisplayName("HU38: elegir la opcion que es el resultado del sorteo acierta")
    void choosingTheResultIsRight() {
        assertThat(corrector.score(AREA_7_BY_3, selected("2"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(AREA_7_BY_3, MAPPER.readTree("{\"selected_index\": 2}")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "3"})
    @DisplayName("HU38: elegir un distractor no acierta")
    void choosingADistractorIsWrong(final String index) {
        assertThat(corrector.score(AREA_7_BY_3, selected(index))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU38: el resultado se redondea como se muestran las opciones (2 decimales)")
    void theResultIsComparedAtTwoDecimals() {
        final JsonNode criterion = MAPPER.readTree("""
                {"formula": "x / 3", "values": {"x": 10}, "options": [3.33, 3.34, 5]}
                """);

        assertThat(corrector.score(criterion, selected("0"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, selected("1"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU38: el numero suelto no alcanza; hay que elegir una opcion")
    void aBareValueIsNotAnAnswer() {
        assertThat(corrector.score(AREA_7_BY_3, MAPPER.readTree("{\"value\": 21}"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU38: un correctIndex fijo en la clave no sirve para acertar: manda el sorteo del intento")
    void aFixedCorrectIndexIsIgnored() {
        final JsonNode withFixedIndex = MAPPER.readTree("""
                {"formula": "b * h", "values": {"b": 7, "h": 3}, "options": [12, 40.5, 21, 8], "correct_index": 0}
                """);

        assertThat(corrector.score(withFixedIndex, selected("0"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "4", "1.5", "\"2\"", "null"})
    @DisplayName("HU32-CA8: un indice fuera de rango o que no es entero da 0")
    void aBadIndexScoresZero(final String index) {
        assertThat(corrector.score(AREA_7_BY_3, selected(index))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU32-CA8: sin opciones o sin sorteo en la clave, o sin respuesta, da 0 y nunca lanza")
    void aBrokenCriterionOrAnswerScoresZero() {
        assertThat(corrector.score(MAPPER.readTree("{\"formula\": \"b * h\", \"values\": {\"b\": 7, \"h\": 3}}"),
                selected("0"))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(MAPPER.readTree("{\"formula\": \"b * h\", \"options\": [21]}"), selected("0")))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(AREA_7_BY_3, MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
