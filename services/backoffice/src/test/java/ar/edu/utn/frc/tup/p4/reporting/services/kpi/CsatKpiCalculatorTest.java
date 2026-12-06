package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
/**
 * Specification of the CSAT KPIs of HU13. The same rules apply to every role
 * (RF-ENC-13, CA2): a course shows its values only with the PAR-18 minimum
 * sample and once its survey closed. Formulas (KPI-01/02) and abstentions
 * outside the denominator (RF-ENC-10) are common to everyone. Answers stay
 * anonymous because the data holds counts only.
 */
class CsatKpiCalculatorTest {

    /** PAR-18 value used by the BDD scenarios of HU13. */
    private static final int MIN_RESPONSES = 5;

    private static SurveyCounts counts(int oneStar, int twoStars, int threeStars, int fourStars, int fiveStars,
                                       int abstentions, boolean surveyClosed) {
        return new SurveyCounts(oneStar, twoStars, threeStars, fourStars, fiveStars, abstentions, surveyClosed);
    }

    private static void assertPercent(String expected, BigDecimal actual) {
        assertNotNull(actual, "Expected a percentage but the value is hidden");
        assertEquals(expected, actual.toPlainString());
    }

    private static void assertValuesHidden(CsatKpiResult result) {
        assertNull(result.satisfactionPercent());
        assertNull(result.detractorsPercent());
        assertNull(result.abstentions());
        assertTrue(result.distribution().isEmpty());
    }

    // ---------------------------------------------------------------- formulas

    @Test
    @DisplayName("Satisfaction is the share of 4 and 5 stars and detractors the share of 1 and 2 stars")
    void calculate_mixedAnswers_returnsSatisfactionAndDetractorsShares() {
        // GIVEN: 2 detractors, 2 neutral and 6 satisfied answers
        SurveyCounts survey = counts(1, 1, 2, 3, 3, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertEquals(10, result.responses());
        assertPercent("60.0", result.satisfactionPercent());
        assertPercent("20.0", result.detractorsPercent());
    }

    @Test
    @DisplayName("Neutral 3 star answers count in the denominator but are neither satisfied nor detractors")
    void calculate_onlyNeutralAnswers_returnsZeroPercentForBothKpis() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 10, 0, 0, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(10, result.responses());
        assertPercent("0.0", result.satisfactionPercent());
        assertPercent("0.0", result.detractorsPercent());
    }

    @Test
    @DisplayName("Abstentions stay out of the denominator but are reported apart (RF-ENC-10)")
    void calculate_withAbstentions_excludesThemFromDenominatorAndReportsThem() {
        // GIVEN: 10 answers (8 satisfied) and 10 abstentions
        SurveyCounts survey = counts(0, 0, 2, 4, 4, 10, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(10, result.responses());
        assertEquals(10, result.abstentions());
        assertPercent("80.0", result.satisfactionPercent());
    }

    @Test
    @DisplayName("Every answer 5 stars gives 100 percent satisfaction and 0 percent detractors")
    void calculate_allFiveStars_returnsFullSatisfaction() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 0, 10, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertPercent("100.0", result.satisfactionPercent());
        assertPercent("0.0", result.detractorsPercent());
    }

    @Test
    @DisplayName("Percentages are rounded to one decimal")
    void calculate_nonExactShare_roundsToOneDecimal() {
        // GIVEN: 4 of 6 satisfied (66.666...) and 2 of 6 detractors (33.333...)
        SurveyCounts survey = counts(2, 0, 0, 0, 4, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertPercent("66.7", result.satisfactionPercent());
        assertPercent("33.3", result.detractorsPercent());
    }

    @Test
    @DisplayName("Rounding is half up: 1 of 16 is 6.25 and becomes 6.3, not 6.2")
    void calculate_exactHalf_roundsHalfUp() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 15, 0, 1, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertPercent("6.3", result.satisfactionPercent());
    }

    @Test
    @DisplayName("The distribution lists the counts from 1 to 5 stars in order")
    void calculate_withAnswers_returnsDistributionOneToFiveStars() {
        // GIVEN
        SurveyCounts survey = counts(1, 2, 3, 4, 5, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(List.of(1, 2, 3, 4, 5), result.distribution());
        assertEquals(15, result.responses());
    }

    @Test
    @DisplayName("The reference targets are 80 percent satisfaction and 10 percent detractors")
    void calculate_withAnswers_carriesTheReferenceTargets() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 5, 5, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertPercent("80", result.satisfactionTarget());
        assertPercent("10", result.detractorsTarget());
    }

    // ------------------------------------- PAR-18 and survey closed (every role)

    @Test
    @DisplayName("With 4 answers and PAR-18 = 5 the sample is insufficient and every value is hidden")
    void calculate_belowMinimum_hidesEveryValueButKeepsTheCount() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 2, 2, 3, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
        assertEquals(4, result.responses());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("With exactly 5 answers and PAR-18 = 5 the values are shown")
    void calculate_exactlyAtMinimum_isAvailable() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 2, 3, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertPercent("100.0", result.satisfactionPercent());
    }

    @Test
    @DisplayName("With 6 answers and PAR-18 = 5 the values are shown")
    void calculate_aboveMinimum_isAvailable() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 3, 3, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
    }

    @Test
    @DisplayName("Abstentions never count towards the minimum sample")
    void calculate_fewAnswersManyAbstentions_isInsufficient() {
        // GIVEN: 3 answers and 20 abstentions
        SurveyCounts survey = counts(0, 0, 0, 2, 1, 20, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
        assertEquals(3, result.responses());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("A different PAR-18 moves the threshold")
    void calculate_customMinimum_usesThatMinimum() {
        // GIVEN: 8 answers
        SurveyCounts survey = counts(0, 0, 0, 4, 4, 0, true);

        // WHEN
        CsatKpiResult belowTen = CsatKpiCalculator.calculate(survey, 10);
        CsatKpiResult belowEight = CsatKpiCalculator.calculate(survey, 8);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, belowTen.status());
        assertEquals(KpiStatus.AVAILABLE, belowEight.status());
    }

    @Test
    @DisplayName("No scores are shown while the survey is open, only the number of answers")
    void calculate_openSurveyEnoughAnswers_isAvailableAfterSurveyClose() {
        // GIVEN: 20 answers and the survey has not closed yet
        SurveyCounts survey = counts(0, 0, 0, 10, 10, 2, false);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE, result.status());
        assertEquals(20, result.responses());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("The scores are shown once the survey closed and the sample is enough")
    void calculate_closedSurveyEnoughAnswers_isAvailable() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 10, 10, 2, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertPercent("100.0", result.satisfactionPercent());
        assertEquals(2, result.abstentions());
    }

    @Test
    @DisplayName("A closed survey with a small sample still shows nothing")
    void calculate_closedSurveySmallSample_isInsufficient() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 2, 1, 0, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("An open survey with a small sample is insufficient, not available after close")
    void calculate_openSurveySmallSample_isInsufficientNotAfterClose() {
        // GIVEN: closing the survey would not make it visible
        SurveyCounts survey = counts(0, 0, 0, 2, 1, 0, false);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
    }

    @Test
    @DisplayName("Zero answers never divide by zero: the sample is just insufficient")
    void calculate_zeroAnswers_isInsufficientWithoutDividingByZero() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 0, 0, 7, true);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, 1);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
        assertEquals(0, result.responses());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("Without a survey summary the KPI answers no data")
    void calculate_noSummary_returnsNoData() {
        // GIVEN: T02 delivered no summary for the course
        SurveyCounts survey = null;

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.NO_DATA, result.status());
        assertEquals(0, result.responses());
        assertValuesHidden(result);
    }

    @Test
    @DisplayName("PAR-18 must be a positive integer")
    void calculate_nonPositiveMinimum_isRejected() {
        // GIVEN
        SurveyCounts survey = counts(0, 0, 0, 5, 5, 0, true);

        // WHEN
        Executable zeroMinimum = () -> CsatKpiCalculator.calculate(survey, 0);
        Executable negativeMinimum = () -> CsatKpiCalculator.calculate(survey, -3);

        // THEN
        assertThrows(IllegalArgumentException.class, zeroMinimum);
        assertThrows(IllegalArgumentException.class, negativeMinimum);
    }

    @Test
    @DisplayName("R3 / A2: With 3 submissions (people) and 9 answers, PAR-18 = 5 hides values due to insufficient sample")
    void calculate_threeSubmissionsNineResponses_isInsufficientSample() {
        // GIVEN: 3 people answered 3 questions each = 9 responses, but submissions = 3 (< PAR-18 = 5)
        SurveyCounts survey = new SurveyCounts(1, 1, 2, 2, 3, 0, true, 40, 3);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.status());
        assertEquals(9, result.responses());
        assertValuesHidden(result);
        assertNotNull(result.participation());
        assertEquals(3, result.participation().submissions());
        assertNull(result.participation().eligible());
        assertNull(result.participation().ratePercent());
        assertNull(result.nps());
    }

    @Test
    @DisplayName("R3 / A4: With 20 submissions and closed survey, status is AVAILABLE and participation/NPS are calculated")
    void calculate_twentySubmissionsClosed_isAvailableWithParticipationAndNps() {
        // GIVEN: 40 eligible, 20 submissions, closed survey
        SurveyCounts survey = new SurveyCounts(1, 2, 5, 12, 8, 3, true, 40, 20);
        NpsCounts nps = new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, nps, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertEquals(28, result.responses());
        assertEquals(3, result.abstentions());
        assertPercent("71.4", result.satisfactionPercent());
        assertPercent("10.7", result.detractorsPercent());

        // Participation
        assertNotNull(result.participation());
        assertEquals(40, result.participation().eligible());
        assertEquals(20, result.participation().submissions());
        assertPercent("50.0", result.participation().ratePercent());

        // NPS
        assertNotNull(result.nps());
        assertEquals(31, result.nps().responses());
        assertPercent("48.4", result.nps().promotersPercent());
        assertPercent("32.3", result.nps().passivesPercent());
        assertPercent("19.4", result.nps().detractorsPercent());
        assertPercent("29.0", result.nps().score());

        // Targets
        assertNotNull(result.targets());
        assertPercent("80", result.targets().satisfiedPercent());
        assertPercent("10", result.targets().detractorPercent());
    }

    @Test
    @DisplayName("A closed survey with NPS and no CSAT answers is AVAILABLE: no CSAT shares, and no division by zero")
    void calculate_closedSurveyWithoutStarAnswers_isAvailableWithoutCsatShares() {
        // GIVEN: 31 people submitted, but the template had no UTN scale, so every star count is zero
        SurveyCounts survey = new SurveyCounts(0, 0, 0, 0, 0, 0, true, 40, 31);
        NpsCounts nps = new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, nps, MIN_RESPONSES);

        // THEN: the CSAT is empty, the participation and the NPS are shown
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertEquals(0, result.responses());
        assertNull(result.satisfactionPercent());
        assertNull(result.detractorsPercent());
        assertTrue(result.distribution().isEmpty());
        assertNotNull(result.participation());
        assertPercent("77.5", result.participation().ratePercent());
        assertNotNull(result.nps());
        assertEquals(31, result.nps().responses());
        assertPercent("29.0", result.nps().score());
    }

    @Test
    @DisplayName("A closed survey where everyone abstained keeps the abstentions and shows no CSAT shares")
    void calculate_closedSurveyOnlyAbstentions_keepsTheAbstentionsWithoutShares() {
        // GIVEN: 6 people submitted and all of them abstained
        SurveyCounts survey = new SurveyCounts(0, 0, 0, 0, 0, 6, true, 10, 6);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, null, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertEquals(6, result.abstentions());
        assertNull(result.satisfactionPercent());
        assertNull(result.detractorsPercent());
        assertTrue(result.distribution().isEmpty());
    }

    @Test
    @DisplayName("NPS answers below PAR-18 are hidden even when enough people submitted the survey")
    void calculate_npsAnswersBelowMinimum_npsIsHidden() {
        // GIVEN: 20 people submitted, but only 4 of them answered the NPS question
        SurveyCounts survey = new SurveyCounts(1, 2, 5, 12, 8, 3, true, 40, 20);
        NpsCounts fewAnswers = new NpsCounts(0, 0, 0, 0, 0, 0, 0, 0, 3, 1);
        NpsCounts enoughAnswers = new NpsCounts(0, 0, 0, 0, 0, 0, 0, 1, 3, 1);

        // WHEN
        CsatKpiResult hidden = CsatKpiCalculator.calculate(survey, fewAnswers, MIN_RESPONSES);
        CsatKpiResult shown = CsatKpiCalculator.calculate(survey, enoughAnswers, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, hidden.status());
        assertNull(hidden.nps());
        assertNotNull(shown.nps());
        assertEquals(5, shown.nps().responses());
    }

    @Test
    @DisplayName("Without NPS block, nps is null even when status is AVAILABLE")
    void calculate_withoutNpsBlock_npsIsNullWhenAvailable() {
        // GIVEN
        SurveyCounts survey = new SurveyCounts(1, 2, 5, 12, 8, 3, true, 40, 20);

        // WHEN
        CsatKpiResult result = CsatKpiCalculator.calculate(survey, null, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.status());
        assertNull(result.nps());
    }
}
