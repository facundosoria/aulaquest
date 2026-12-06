package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TrueFalseCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final TrueFalseCorrector corrector = new TrueFalseCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("supportedType is TRUE_FALSE")
    void supportedType_isTrueFalse() {
        assertEquals(ItemType.TRUE_FALSE, corrector.supportedType());
    }

    @Test
    @DisplayName("The correct value scores 1, for true and for false")
    void score_correctValueScoresOne() {
        assertThat(corrector.score(json("{\"correct_value\":true}"), json("{\"value\":true}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(json("{\"correct_value\":false}"), json("{\"value\":false}")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("The opposite value scores 0")
    void score_wrongValueScoresZero() {
        assertThat(corrector.score(json("{\"correct_value\":true}"), json("{\"value\":false}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Plan B: el corrector lee solo correct_value; camelCase se normaliza antes de guardar")
    void score_readsOnlySnakeCaseCriterion() {
        assertThat(corrector.score(json("{\"correct_value\":false}"), json("{\"value\":false}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(json("{\"correctValue\":false}"), json("{\"value\":false}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("CA8 - an unanswered question scores 0")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json("{\"correct_value\":true}"), MissingNode.getInstance()))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "true", "{}", "{\"value\":\"true\"}", "{\"value\":1}", "{\"value\":null}"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json("{\"correct_value\":true}"), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Penalty - with scoring.floor -100 a wrong answer scores -1, a blank one still 0")
    void score_wrongAnswerTakesThePenalty() {
        final JsonNode criterion = json("{\"correct_value\":true,\"scoring\":{\"floor\":-100}}");
        assertThat(corrector.score(criterion, json("{\"value\":false}"))).isEqualByComparingTo("-1");
        assertThat(corrector.score(criterion, json("{\"value\":true}"))).isEqualByComparingTo("1");
        assertThat(corrector.score(criterion, json("{}"))).isEqualByComparingTo("0");
    }
}
