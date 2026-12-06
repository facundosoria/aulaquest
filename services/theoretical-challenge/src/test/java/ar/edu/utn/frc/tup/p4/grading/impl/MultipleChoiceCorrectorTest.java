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

class MultipleChoiceCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final MultipleChoiceCorrector corrector = new MultipleChoiceCorrector();

    /** Two right options (0, 1) out of five; the other three add up to -200 %. */
    private static final String WEIGHTED_WITH_PENALTIES = "{\"correct_index\":0,\"weights\":[50,50,-70,-70,-60],"
            + "\"scoring\":{\"mode\":\"WEIGHTED\",\"floor\":%d}}";

    private static final String MARKED_CORRECT = "{\"correct_index\":0,\"correct_indexes\":[0,1],"
            + "\"scoring\":{\"mode\":\"%s\",\"floor\":%d}}";

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("supportedType is MULTIPLE_CHOICE")
    void supportedType_isMultipleChoice() {
        assertEquals(ItemType.MULTIPLE_CHOICE, corrector.supportedType());
    }

    @Test
    @DisplayName("The correct index scores 1")
    void score_correctIndexScoresOne() {
        assertThat(corrector.score(json("{\"correct_index\":2}"), json("{\"selected_index\":2}")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("Another index scores 0")
    void score_wrongIndexScoresZero() {
        assertThat(corrector.score(json("{\"correct_index\":2}"), json("{\"selected_index\":1}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("snake_case keys, as the shared front sends them, are accepted on both sides")
    void score_acceptsSnakeCase() {
        assertThat(corrector.score(json("{\"correct_index\":0}"), json("{\"selected_index\":0}")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("CA8 - an unanswered question scores 0")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json("{\"correct_index\":0}"), MissingNode.getInstance()))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json("{\"correct_index\":0}"), null)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("SINGLE with a missing correctIndex scores 0, it does not blow up")
    void score_singleWithoutCorrectIndexScoresZero() {
        assertThat(corrector.score(json("{}"), json("{\"selected_index\":0}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("ALL_OR_NOTHING with no correct options declared scores 0")
    void score_allOrNothingWithoutCorrectScoresZero() {
        assertThat(corrector.score(json("{\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}"),
                json("{\"selected_indexes\":[0]}"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("PARTIAL_WRONG_CANCELS with no correct options declared scores 0")
    void score_partialWithoutCorrectScoresZero() {
        assertThat(corrector.score(json("{\"scoring\":{\"mode\":\"PARTIAL_WRONG_CANCELS\"}}"),
                json("{\"selected_indexes\":[0]}"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Without correctIndexes, the correct options are inferred from the positive weights")
    void score_correctInferredFromPositiveWeights() {
        // ALL_OR_NOTHING sin correctIndexes: la unica opcion con peso positivo (la 0) es la correcta.
        assertThat(corrector.score(json("{\"weights\":[100,-50],\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}"),
                json("{\"selected_indexes\":[0]}"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("Without correctIndexes nor weights, the legacy correctIndex is used as the only correct option")
    void score_correctFallsBackToLegacyCorrectIndex() {
        assertThat(corrector.score(json("{\"correct_index\":1,\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}"),
                json("{\"selected_indexes\":[1]}"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "\"0\"", "[0]", "{}", "{\"selected_index\":\"0\"}", "{\"selected_index\":0.5}"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json("{\"correct_index\":0}"), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // --- scoring.mode / scoring.floor ---------------------------------------------

    private BigDecimal scoreOf(final String criterion, final String selectedIndexes) {
        return corrector.score(json(criterion), json("{\"selected_indexes\":" + selectedIndexes + "}"));
    }

    @Test
    @DisplayName("SINGLE with penalty - a wrong option scores -1, a blank one 0")
    void score_singleWithPenalty() {
        final String criterion = "{\"correct_index\":2,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}";
        assertThat(corrector.score(json(criterion), json("{\"selected_index\":2}"))).isEqualByComparingTo("1");
        assertThat(corrector.score(json(criterion), json("{\"selected_index\":1}"))).isEqualByComparingTo("-1");
        assertThat(corrector.score(json(criterion), json("{\"selected_indexes\":[]}"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("WEIGHTED - the marked weights add up: both right options give 1, one right and one wrong -0.2")
    void score_weightedAddsTheMarkedWeights() {
        final String criterion = WEIGHTED_WITH_PENALTIES.formatted(-100);
        assertThat(scoreOf(criterion, "[0,1]")).isEqualByComparingTo("1");
        assertThat(scoreOf(criterion, "[0,2]")).isEqualByComparingTo("-0.2");
    }

    @Test
    @DisplayName("WEIGHTED - marking all five would give -100 %: with floor -100 it is -1, with floor 0 it is 0")
    void score_weightedMarkingEverythingStopsAtTheFloor() {
        assertThat(scoreOf(WEIGHTED_WITH_PENALTIES.formatted(-100), "[0,1,2,3,4]")).isEqualByComparingTo("-1");
        assertThat(scoreOf(WEIGHTED_WITH_PENALTIES.formatted(0), "[0,1,2,3,4]")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("WEIGHTED is the mode of an older key that brings weights and no scoring")
    void score_weightsWithoutScoringAreWeighted() {
        assertThat(scoreOf("{\"correct_index\":0,\"weights\":[50,50,0]}", "[0]")).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("ALL_OR_NOTHING - exactly the right ones give 1, a missing one 0, a wrong one the floor")
    void score_allOrNothing() {
        final String withPenalty = MARKED_CORRECT.formatted("ALL_OR_NOTHING", -100);
        assertThat(scoreOf(withPenalty, "[0,1]")).isEqualByComparingTo("1");
        assertThat(scoreOf(withPenalty, "[0]")).isEqualByComparingTo("0");
        assertThat(scoreOf(withPenalty, "[0,1,2]")).isEqualByComparingTo("-1");
        assertThat(scoreOf(MARKED_CORRECT.formatted("ALL_OR_NOTHING", 0), "[0,1,2]")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("PARTIAL_WRONG_CANCELS - each right one adds its share, any wrong one takes it to the floor")
    void score_partialWrongCancels() {
        final String withPenalty = MARKED_CORRECT.formatted("PARTIAL_WRONG_CANCELS", -100);
        assertThat(scoreOf(withPenalty, "[1]")).isEqualByComparingTo("0.5");
        assertThat(scoreOf(withPenalty, "[0,1]")).isEqualByComparingTo("1");
        assertThat(scoreOf(withPenalty, "[1,3]")).isEqualByComparingTo("-1");
        assertThat(scoreOf(MARKED_CORRECT.formatted("PARTIAL_WRONG_CANCELS", 0), "[1,3]")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("snake_case selected_indexes and correct_indexes, as the shared front sends them, are accepted")
    void score_acceptsSnakeCaseIndexes() {
        final String criterion = "{\"correct_index\":0,\"correct_indexes\":[0,1],"
                + "\"scoring\":{\"mode\":\"ALL_OR_NOTHING\",\"floor\":0}}";
        assertThat(corrector.score(json(criterion), json("{\"selected_indexes\":[1,0]}"))).isEqualByComparingTo("1");
    }

    // --- HU69: pesos sin scoring (piso 0) ---------------------------------------

    @Test
    @DisplayName("HU69 - decimal weights 33,33 x3 all marked score 1, not 0,9999")
    void score_weights_decimalsAllMarkedScoreOne() {
        JsonNode criterion = json("{\"weights\": [33.33, 33.33, 33.33, 0]}");
        JsonNode response = json("{\"selected_indexes\": [0, 1, 2]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU69 - decimal weights: one marked 33,33 of 99,99 positive scores 0,3333")
    void score_weights_decimalOneMarkedOverPositiveTotal() {
        JsonNode criterion = json("{\"weights\": [33.33, 33.33, 33.33, 0]}");
        JsonNode response = json("{\"selected_indexes\": [0]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.3333"));
    }

    @Test
    @DisplayName("HU69 - weights 33,33333 x3 all marked score 1, and one negative 5-decimal weight floors at 0")
    void score_weights_fiveDecimalsAllMarkedScoreOne() {
        JsonNode criterion = json("{\"weights\": [33.33333, 33.33333, 33.33333, 0]}");

        assertThat(corrector.score(criterion, json("{\"selected_indexes\": [0, 1, 2]}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, json("{\"selected_indexes\": [0]}")))
                .isEqualByComparingTo(new BigDecimal("0.3333"));

        JsonNode withNegative = json("{\"weights\": [83.33333, 16.66667, -83.33333, 0]}");
        assertThat(corrector.score(withNegative, json("{\"selected_indexes\": [0, 1]}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(withNegative, json("{\"selected_indexes\": [2]}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU69 - integer weights summing 100 score the same as before")
    void score_weights_integersKeepTheSameFraction() {
        JsonNode criterion = json("{\"weights\": [60, 40, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.6"));
    }

    @Test
    @DisplayName("HU69 - selecting all positive options scores 1.0")
    void score_weights_allPositivesSelectedScoresOne() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0, 1]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU69 - partial positive selection scores proportional fraction")
    void score_weights_partialPositiveSelectedScoresFraction() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    @DisplayName("HU69 Escenario 2 - negative weight reduces score and clamps to zero")
    void score_weights_negativeCancelsPositiveAndClampsToZero() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0, 2]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU69 - only negative weights selected clamps to zero")
    void score_weights_onlyNegativesSelectedClampsToZero() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [2, 3]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU69 - accepts single selectedIndex with weights criterion")
    void score_weights_acceptsSingleSelectedIndex() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100]}");
        JsonNode response = json("{\"selected_index\": 0}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    @DisplayName("HU69 - accepts snake_case selected_indexes")
    void score_weights_acceptsSnakeCaseSelectedIndexes() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0, 1]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU69 - duplicate selected indexes are counted only once")
    void score_weights_ignoresDuplicateIndexes() {
        JsonNode criterion = json("{\"weights\": [50, 50, -100, -100]}");
        JsonNode response = json("{\"selected_indexes\": [0, 0]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    @DisplayName("HU69 - legacy correctIndex accepts selectedIndexes if matching single index")
    void score_legacyCorrectIndex_acceptsSelectedIndexes() {
        JsonNode criterion = json("{\"correct_index\": 2}");

        assertThat(corrector.score(criterion, json("{\"selected_indexes\": [2]}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, json("{\"selected_indexes\": [1, 2]}")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU69 - scoring WEIGHTED con piso 0: tres correctas de 33,33 marcadas todas dan 1")
    void score_weightedWithScoring_decimalsAllMarkedScoreOne() {
        JsonNode criterion = json("{\"weights\": [33.33, 33.33, 33.33, 0],"
                + " \"scoring\": {\"mode\": \"WEIGHTED\", \"floor\": 0}}");
        JsonNode response = json("{\"selected_indexes\": [0, 1, 2]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU69 - scoring WEIGHTED con piso 0: una de tres correctas de 33,33 marcada da 0,3333")
    void score_weightedWithScoring_decimalOneMarkedScoresFraction() {
        JsonNode criterion = json("{\"weights\": [33.33, 33.33, 33.33, 0],"
                + " \"scoring\": {\"mode\": \"WEIGHTED\", \"floor\": 0}}");
        JsonNode response = json("{\"selected_indexes\": [0]}");

        assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.3333"));
    }
}
