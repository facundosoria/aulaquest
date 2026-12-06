package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Specification of the survey aggregate received from T02: counts only, never
 * an individual answer (RF-ENC-04).
 */
@Tag("unit")
class SurveyCountsTest {

    @Test
    @DisplayName("The number of answers is the sum of the five star counts")
    void responses_fiveStarCounts_returnsTheirSum() {
        // GIVEN
        SurveyCounts survey = new SurveyCounts(1, 2, 3, 4, 5, 0, true);

        // WHEN
        int responses = survey.responses();

        // THEN
        assertEquals(15, responses);
    }

    @Test
    @DisplayName("Abstentions are not answers")
    void responses_withAbstentions_ignoresThem() {
        // GIVEN
        SurveyCounts survey = new SurveyCounts(0, 0, 0, 2, 3, 40, true);

        // WHEN
        int responses = survey.responses();

        // THEN
        assertEquals(5, responses);
    }

    @Test
    @DisplayName("A count cannot be negative")
    void constructor_negativeStarCount_isRejected() {
        // GIVEN: a negative count in the first and in the last star
        // WHEN
        Executable negativeOneStar = () -> new SurveyCounts(-1, 0, 0, 0, 0, 0, true);
        Executable negativeFiveStars = () -> new SurveyCounts(0, 0, 0, 0, -1, 0, true);

        // THEN
        assertThrows(IllegalArgumentException.class, negativeOneStar);
        assertThrows(IllegalArgumentException.class, negativeFiveStars);
    }

    @Test
    @DisplayName("The abstentions cannot be negative")
    void constructor_negativeAbstentions_isRejected() {
        // GIVEN: a negative number of abstentions
        // WHEN
        Executable negativeAbstentions = () -> new SurveyCounts(0, 0, 0, 0, 0, -1, true);

        // THEN
        assertThrows(IllegalArgumentException.class, negativeAbstentions);
    }

    @Test
    @DisplayName("All counts at zero yield zero answers")
    void responses_allZeroCounts_returnsZero() {
        // GIVEN
        SurveyCounts survey = new SurveyCounts(0, 0, 0, 0, 0, 0, false);

        // WHEN
        int responses = survey.responses();

        // THEN
        assertEquals(0, responses);
    }

    @Test
    @DisplayName("A negative count in the middle stars is rejected with a clear message")
    void constructor_negativeMiddleStarCount_isRejectedWithMessage() {
        // GIVEN: a negative count in the two, three and four star buckets
        // WHEN
        Executable negativeTwoStars = () -> new SurveyCounts(0, -1, 0, 0, 0, 0, true);
        Executable negativeThreeStars = () -> new SurveyCounts(0, 0, -1, 0, 0, 0, true);
        Executable negativeFourStars = () -> new SurveyCounts(0, 0, 0, -1, 0, 0, true);

        // THEN
        final IllegalArgumentException twoStarsError =
                assertThrows(IllegalArgumentException.class, negativeTwoStars);
        assertEquals("Survey counts cannot be negative", twoStarsError.getMessage());
        final IllegalArgumentException threeStarsError =
                assertThrows(IllegalArgumentException.class, negativeThreeStars);
        assertEquals("Survey counts cannot be negative", threeStarsError.getMessage());
        final IllegalArgumentException fourStarsError =
                assertThrows(IllegalArgumentException.class, negativeFourStars);
        assertEquals("Survey counts cannot be negative", fourStarsError.getMessage());
    }
}
