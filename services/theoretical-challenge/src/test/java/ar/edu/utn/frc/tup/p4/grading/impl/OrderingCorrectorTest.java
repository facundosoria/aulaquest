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

class OrderingCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String CRITERION = "{\"order\":[\"A\",\"B\",\"C\",\"D\"]}";

    private final OrderingCorrector corrector = new OrderingCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("supportedType is ORDERING")
    void supportedType_isOrdering() {
        assertEquals(ItemType.ORDERING, corrector.supportedType());
    }

    @Test
    @DisplayName("The exact sequence scores 1")
    void score_exactSequenceScoresOne() {
        assertThat(corrector.score(json(CRITERION), json("{\"order\":[\"A\",\"B\",\"C\",\"D\"]}")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("CA3 - two elements swapped score 0")
    void score_twoSwappedScoreZero() {
        assertThat(corrector.score(json(CRITERION), json("{\"order\":[\"A\",\"C\",\"B\",\"D\"]}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("CA3 - an incomplete sequence scores 0 even if its prefix is right")
    void score_incompleteSequenceScoresZero() {
        assertThat(corrector.score(json(CRITERION), json("{\"order\":[\"A\",\"B\",\"C\"]}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Comparison is exact: case differences do not count as a hit")
    void score_isCaseSensitive() {
        assertThat(corrector.score(json(CRITERION), json("{\"order\":[\"a\",\"B\",\"C\",\"D\"]}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("CA8 - an unanswered question scores 0")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[\"A\",\"B\",\"C\",\"D\"]", "{}", "{\"order\":\"ABCD\"}",
            "{\"order\":[\"A\",\"B\",\"C\",[\"D\"]]}", "{\"order\":[]}"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json(CRITERION), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
