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

class MatchingCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String CRITERION = "{\"pairs\":["
            + "{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
            + "{\"left\":\"3\",\"right\":\"c\"},{\"left\":\"4\",\"right\":\"d\"}]}";

    private final MatchingCorrector corrector = new MatchingCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode pairs(final String... leftRight) {
        final StringBuilder json = new StringBuilder("{\"pairs\":[");
        for (int i = 0; i < leftRight.length; i += 2) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"left\":\"").append(leftRight[i]).append("\",\"right\":\"").append(leftRight[i + 1]).append("\"}");
        }
        return json(json.append("]}").toString());
    }

    @Test
    @DisplayName("supportedType is MATCHING")
    void supportedType_isMatching() {
        assertEquals(ItemType.MATCHING, corrector.supportedType());
    }

    @Test
    @DisplayName("All pairs right score 1, in any order")
    void score_allPairsRightScoreOne() {
        assertThat(corrector.score(json(CRITERION), pairs("4", "d", "2", "b", "1", "a", "3", "c")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("CA2 - two of four pairs right score half")
    void score_twoOfFourScoreHalf() {
        assertThat(corrector.score(json(CRITERION), pairs("1", "a", "2", "b", "3", "d", "4", "c")))
                .isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("CA2 - one of three pairs right scores a third, without losing precision before the points")
    void score_oneOfThreeKeepsPrecision() {
        final JsonNode criterion = json("{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},"
                + "{\"left\":\"2\",\"right\":\"b\"},{\"left\":\"3\",\"right\":\"c\"}]}");
        final BigDecimal fraction = corrector.score(criterion, pairs("1", "a"));
        assertThat(new BigDecimal("33.33").multiply(fraction).setScale(2, java.math.RoundingMode.HALF_UP))
                .isEqualByComparingTo("11.11");
    }

    @Test
    @DisplayName("Repeating the same left does not add hits: only the first one counts")
    void score_repeatedLeftCountsOnce() {
        assertThat(corrector.score(json(CRITERION), pairs("1", "a", "1", "a", "1", "a", "1", "a")))
                .isEqualByComparingTo("0.25");
        assertThat(corrector.score(json(CRITERION), pairs("1", "b", "1", "a")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("A malformed pair is skipped without discarding the others")
    void score_malformedPairIsSkipped() {
        final JsonNode response = json("{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":2,\"right\":\"b\"},\"x\"]}");
        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo("0.25");
    }

    @Test
    @DisplayName("CA8 - an unanswered question scores 0")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "{\"pairs\":\"1a\"}", "{\"pairs\":[]}"})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json(CRITERION), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
