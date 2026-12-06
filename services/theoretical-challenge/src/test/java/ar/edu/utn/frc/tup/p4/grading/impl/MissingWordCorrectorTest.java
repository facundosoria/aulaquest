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
import java.math.MathContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HU41 - Correccion de palabra perdida (#3086, #3091).
 *
 * <p>Cada hueco se corrige 1:1 contra su entrada del criterion, en la misma
 * posicion. La fraccion es la cantidad de huecos acertados sobre el total de
 * huecos del criterion. Los puntos del item los reparte despues
 * {@code GradingService} (CI-69, ver {@code GradingServiceTest}).</p>
 */
class MissingWordCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String CRITERION = "{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1}]}";
    private static final String THREE_GAPS = "{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1},{\"correct_index\":2}]}";

    private static final BigDecimal ONE_THIRD = fraction(1, 3);
    private static final BigDecimal TWO_THIRDS = fraction(2, 3);

    private final MissingWordCorrector corrector = new MissingWordCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static BigDecimal fraction(final int hits, final int total) {
        return BigDecimal.valueOf(hits).divide(BigDecimal.valueOf(total), MathContext.DECIMAL64);
    }

    private static JsonNode selected(final int... indexes) {
        final StringBuilder json = new StringBuilder("{\"selected_indexes\":[");
        for (int i = 0; i < indexes.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(indexes[i]);
        }
        return json(json.append("]}").toString());
    }

    @Test
    @DisplayName("supportedType is MISSING_WORD")
    void supportedType_isMissingWord() {
        assertEquals(ItemType.MISSING_WORD, corrector.supportedType());
    }

    @Test
    @DisplayName("All gaps right score 1")
    void score_allGapsRightScoreOne() {
        assertThat(corrector.score(json(CRITERION), selected(0, 1))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("One of two gaps right scores half")
    void score_oneOfTwoGapsScoresHalf() {
        assertThat(corrector.score(json(CRITERION), selected(0, 0))).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("Partial score is proportional to the gaps right: 3/3, 2/3, 1/3 and 0/3")
    void score_partialScoreIsProportionalToTheGapsRight() {
        assertThat(corrector.score(json(THREE_GAPS), selected(0, 1, 2))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(json(THREE_GAPS), selected(0, 1, 0))).isEqualByComparingTo(TWO_THIRDS);
        assertThat(corrector.score(json(THREE_GAPS), selected(0, 0, 0))).isEqualByComparingTo(ONE_THIRD);
        assertThat(corrector.score(json(THREE_GAPS), selected(1, 0, 0))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Each gap is graded independently in its own position: first and last right, middle wrong, is 2/3")
    void score_eachGapIsGradedInItsOwnPosition() {
        assertThat(corrector.score(json(THREE_GAPS), selected(0, 2, 2))).isEqualByComparingTo(TWO_THIRDS);
    }

    @Test
    @DisplayName("Right indexes in the wrong gaps do not count: the position matters, not the set of indexes")
    void score_rightIndexesInTheWrongGapsDoNotCount() {
        assertThat(corrector.score(json(THREE_GAPS), selected(2, 0, 1))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Extra answers beyond the gaps of the criterion are ignored and never push the score over 1")
    void score_extraAnswersAreIgnored() {
        assertThat(corrector.score(json(CRITERION), selected(0, 1, 2, 3))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(json(CRITERION), selected(0, 0, 1, 1))).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("selected_indexes, as the shared front sends it, is accepted")
    void score_acceptsSnakeCaseSelectedIndexes() {
        JsonNode response = json("{\"selected_indexes\":[0,1]}");

        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("correct_index in the criterion, as the shared front sends it, is accepted")
    void score_acceptsSnakeCaseCorrectIndex() {
        JsonNode criterion = json("{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1}]}");

        assertThat(corrector.score(criterion, selected(0, 1))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("A gap left unanswered does not zero the gaps that were answered right")
    void score_anUnansweredGapDoesNotZeroTheRest() {
        JsonNode response = json("{\"selected_indexes\":[0,null]}");

        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("A shorter selectedIndexes than gaps still scores the ones it answers")
    void score_aShorterSelectedIndexesScoresTheOnesItAnswers() {
        JsonNode response = json("{\"selected_indexes\":[0]}");

        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo("0.5");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"1\"", "{}", "[1]", "true", "1.5"})
    @DisplayName("A malformed middle gap scores 0 in that gap only: the other two still count")
    void score_aMalformedGapOnlyLosesThatGap(final String middle) {
        JsonNode response = json("{\"selected_indexes\":[0," + middle + ",2]}");

        assertThat(corrector.score(json(THREE_GAPS), response)).isEqualByComparingTo(TWO_THIRDS);
    }

    @Test
    @DisplayName("A decimal index is not truncated to the right one: 0.5 is not index 0")
    void score_aDecimalIndexIsNotTruncated() {
        JsonNode response = json("{\"selected_indexes\":[0.5,1.9,2]}");

        assertThat(corrector.score(json(THREE_GAPS), response)).isEqualByComparingTo(ONE_THIRD);
    }

    @Test
    @DisplayName("A criterion without gaps scores 0 instead of dividing by zero")
    void score_aCriterionWithoutGapsScoresZero() {
        assertThat(corrector.score(json("{\"gaps\":[]}"), selected(0))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json("{}"), selected(0))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("An unanswered question scores 0 without throwing")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json(CRITERION), null)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "[0,1]", "{\"selected_indexes\":0}", "{\"selected_indexes\":\"0,1\"}", "{\"selected_indexes\":null}"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json(CRITERION), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
