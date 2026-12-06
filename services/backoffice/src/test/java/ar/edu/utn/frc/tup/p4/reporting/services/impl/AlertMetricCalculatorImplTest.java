package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AlertMetricCalculatorImpl}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for AlertMetricCalculatorImpl")
class AlertMetricCalculatorImplTest {

    private static final String COURSE_ID = "CS-101";

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private SurveySummaryRepository surveySummaryRepository;

    @Mock
    private StudentActivitySummaryRepository studentActivitySummaryRepository;

    @Mock
    private CohortRosterRepository cohortRosterRepository;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    @InjectMocks
    private AlertMetricCalculatorImpl calculator;

    @Test
    @DisplayName("computeMetric: null indicator or blank courseId returns null")
    void computeMetric_nullInputs_returnsNull() {
        // GIVEN

        // WHEN
        final BigDecimal r1 = calculator.computeMetric(null, COURSE_ID);
        final BigDecimal r2 = calculator.computeMetric(AlertIndicator.FAILURE_RATE, null);
        final BigDecimal r3 = calculator.computeMetric(AlertIndicator.FAILURE_RATE, "  ");

        // THEN
        assertNull(r1);
        assertNull(r2);
        assertNull(r3);
    }

    @Test
    @DisplayName("computeMetric: HIGH_RISK_STUDENTS_RATE calculates correctly")
    void computeMetric_highRiskRate_calculatesCorrectly() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").riskLevel(RiskLevel.RED).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").riskLevel(RiskLevel.GREEN).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("50.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: HIGH_RISK_STUDENTS_RATE with empty summaries returns null")
    void computeMetric_highRiskRateEmpty_returnsNull() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID);

        // THEN
        assertNull(rate);
    }

    @Test
    @DisplayName("computeMetric: FAILURE_RATE is over the settled challenges, not the attempts")
    void computeMetric_failureRate_calculatesCorrectly() {
        // GIVEN: 4 failed out of 20 settled challenges; the attempts would give 9 of 40
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(20).failed(8).challengesPassed(7).challengesFailed(3).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").attempts(20).failed(1).challengesPassed(9).challengesFailed(1).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("20.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: FAILURE_RATE with zero attempts returns zero")
    void computeMetric_failureRateZeroAttempts_returnsZero() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(0).failed(0).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("0.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: INACTIVITY_DAYS calculates max inactive days")
    void computeMetric_inactivityDays_calculatesCorrectly() {
        // GIVEN
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").lastActivityAt(now.minusDays(5)).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").lastActivityAt(now.minusDays(12)).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal days = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);

        // THEN
        assertNotNull(days);
        assertEquals(new BigDecimal("12.00"), days);
    }

    @Test
    @DisplayName("computeMetric: INACTIVITY_DAYS with no activity timestamps returns zero")
    void computeMetric_inactivityDaysNoActivity_returnsZero() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").lastActivityAt(null).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1));

        // WHEN
        final BigDecimal days = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);

        // THEN
        assertNotNull(days);
        assertEquals(new BigDecimal("0.00"), days);
    }

    @Test
    @DisplayName("computeMetric: DROPOUT_RATE calculates percentage of students with 0 attempts")
    void computeMetric_dropoutRate_calculatesCorrectly() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(0).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").attempts(5).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.DROPOUT_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("50.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: CSAT_SATISFACTION calculates correctly when sample meets PAR-18")
    void computeMetric_csatSatisfaction_calculatesCorrectly() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        final SurveySummary summary = new SurveySummary(
                COURSE_ID, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, 8, 12, 0, true, null, null);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary));

        // WHEN
        final BigDecimal csat = calculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID);

        // THEN
        assertNotNull(csat);
        assertEquals(new BigDecimal("100.00"), csat);
    }

    @Test
    @DisplayName("computeMetric: CSAT_SATISFACTION returns null when responses below PAR-18 sample")
    void computeMetric_csatSatisfaction_insufficientSample_returnsNull() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        final SurveySummary summary = new SurveySummary(
                COURSE_ID, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, 1, 2, 0, true, null, null);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary));

        // WHEN
        final BigDecimal csat = calculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID);

        // THEN
        assertNull(csat);
    }

    @Test
    @DisplayName("computeMetric: CSAT returns null, without failing, for a closed survey with no star answers")
    void computeMetric_csatWithoutStarAnswers_returnsNull() {
        // GIVEN: 31 people submitted, but the template had no CSAT scale (every star is zero)
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        final SurveySummary summary = new SurveySummary(
                COURSE_ID, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, 0, 0, 0, true, 40, 31);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary));

        // WHEN
        final BigDecimal csat = calculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID);

        // THEN
        assertNull(csat);
    }

    @Test
    @DisplayName("computeMetric: CSAT_DETRACTORS calculates correctly from COURSE dimension")
    void computeMetric_csatDetractors_calculatesFromCourseDimension() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        final SurveySummary summary = new SurveySummary(
                COURSE_ID, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 5, 5, 0, 0, 10, 0, true, null, null);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary));

        // WHEN
        final BigDecimal detractors = calculator.computeMetric(AlertIndicator.CSAT_DETRACTORS, COURSE_ID);

        // THEN
        assertNotNull(detractors);
        assertEquals(new BigDecimal("50.00"), detractors);
    }

    @Test
    @DisplayName("computeMetric: CSAT with no course survey summary returns null without fallback")
    void computeMetric_csatNotFound_returnsNull() {
        // GIVEN
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.empty());

        // WHEN
        final BigDecimal csat = calculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID);

        // THEN
        assertNull(csat);
    }

    @Test
    @DisplayName("computeMetric: with explicit minimumSample computes CSAT correctly")
    void computeMetric_withExplicitMinimumSample_computesCorrectly() {
        // GIVEN
        final SurveySummary summary = new SurveySummary(
                COURSE_ID, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 2, 1, 0, 3, 4, 0, true, null, null);
        when(surveySummaryRepository.findByCourseIdAndDimension(COURSE_ID, SurveyDimension.COURSE))
                .thenReturn(Optional.of(summary));

        // WHEN
        final BigDecimal csat = calculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID, 10);

        // THEN
        assertNotNull(csat);
        assertEquals(new BigDecimal("70.00"), csat);
    }

    @Test
    @DisplayName("getAvailableCourses: merges distinct courses from activity and roster")
    void getAvailableCourses_mergesCourses() {
        // GIVEN
        when(studentActivitySummaryRepository.findDistinctCourseIds()).thenReturn(List.of(COURSE_ID, "CS-102"));
        when(cohortRosterRepository.findDistinctCourseIds()).thenReturn(List.of("CS-102", "CS-103"));

        // WHEN
        final List<String> courses = calculator.getAvailableCourses();

        // THEN
        assertNotNull(courses);
        assertEquals(3, courses.size());
        assertTrue(courses.contains(COURSE_ID));
        assertTrue(courses.contains("CS-102"));
        assertTrue(courses.contains("CS-103"));
    }

    @Test
    @DisplayName("computeMetric: a null cohort summary makes every repository-backed indicator return null")
    void computeMetric_nullCohortSummary_returnsNull() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(null);

        // WHEN
        final BigDecimal highRisk = calculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID);
        final BigDecimal failure = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);
        final BigDecimal inactivity = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);
        final BigDecimal dropout = calculator.computeMetric(AlertIndicator.DROPOUT_RATE, COURSE_ID);

        // THEN
        assertNull(highRisk);
        assertNull(failure);
        assertNull(inactivity);
        assertNull(dropout);
    }

    @Test
    @DisplayName("computeMetric: FAILURE_RATE ignores summaries with null attempts and failed counts")
    void computeMetric_failureRateNullCounts_returnsZero() {
        // GIVEN
        final StudentActivitySummaryDto withNulls = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(null).failed(null).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(withNulls));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("0.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: INACTIVITY_DAYS keeps the maximum when a later summary is more recent")
    void computeMetric_inactivityDaysLaterMoreRecent_keepsMaximum() {
        // GIVEN
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final StudentActivitySummaryDto older = StudentActivitySummaryDto.builder()
                .studentId("S1").lastActivityAt(now.minusDays(12)).build();
        final StudentActivitySummaryDto newer = StudentActivitySummaryDto.builder()
                .studentId("S2").lastActivityAt(now.minusDays(3)).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(older, newer));

        // WHEN
        final BigDecimal days = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);

        // THEN
        assertNotNull(days);
        assertEquals(new BigDecimal("12.00"), days);
    }

    @Test
    @DisplayName("computeMetric: DROPOUT_RATE counts summaries with null attempts as dropped")
    void computeMetric_dropoutRateNullAttempts_countsAsDropped() {
        // GIVEN
        final StudentActivitySummaryDto withoutAttempts = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(null).build();
        final StudentActivitySummaryDto withAttempts = StudentActivitySummaryDto.builder()
                .studentId("S2").attempts(5).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(withoutAttempts, withAttempts));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.DROPOUT_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("50.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: an empty cohort summary makes the repository-backed indicators return null")
    void computeMetric_emptyCohortSummary_returnsNull() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        final BigDecimal failure = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);
        final BigDecimal inactivity = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);
        final BigDecimal dropout = calculator.computeMetric(AlertIndicator.DROPOUT_RATE, COURSE_ID);

        // THEN
        assertNull(failure);
        assertNull(inactivity);
        assertNull(dropout);
    }

    @Test
    @DisplayName("getAvailableCourses: null answers from both repositories yield an empty list")
    void getAvailableCourses_nullRepositories_returnsEmptyList() {
        // GIVEN
        when(studentActivitySummaryRepository.findDistinctCourseIds()).thenReturn(null);
        when(cohortRosterRepository.findDistinctCourseIds()).thenReturn(null);

        // WHEN
        final List<String> courses = calculator.getAvailableCourses();

        // THEN
        assertNotNull(courses);
        assertTrue(courses.isEmpty());
    }

    @Test
    @DisplayName("computeMetric: HIGH_RISK_STUDENTS_RATE with every student red returns 100.00")
    void computeMetric_highRiskAllRed_returnsHundred() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").riskLevel(RiskLevel.RED).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").riskLevel(RiskLevel.RED).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("100.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: FAILURE_RATE rounds half up to two decimals (1 of 800 -> 0.13, not HALF_EVEN 0.12)")
    void computeMetric_failureRateFraction_roundsHalfUp() {
        // GIVEN exactly one failed challenge among 800 settled ones -> 0.125 %
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(800).challengesPassed(799).challengesFailed(1).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID);

        // THEN only HALF_UP yields 0.13; HALF_EVEN would yield 0.12
        assertNotNull(rate);
        assertEquals(new BigDecimal("0.13"), rate);
    }

    @Test
    @DisplayName("computeMetric: DROPOUT_RATE with every student at zero attempts returns 100.00")
    void computeMetric_dropoutAllZeroAttempts_returnsHundred() {
        // GIVEN
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").attempts(0).build();
        final StudentActivitySummaryDto s2 = StudentActivitySummaryDto.builder()
                .studentId("S2").attempts(0).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1, s2));

        // WHEN
        final BigDecimal rate = calculator.computeMetric(AlertIndicator.DROPOUT_RATE, COURSE_ID);

        // THEN
        assertNotNull(rate);
        assertEquals(new BigDecimal("100.00"), rate);
    }

    @Test
    @DisplayName("computeMetric: INACTIVITY_DAYS with a future activity timestamp returns zero")
    void computeMetric_inactivityFutureTimestamp_returnsZero() {
        // GIVEN
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final StudentActivitySummaryDto s1 = StudentActivitySummaryDto.builder()
                .studentId("S1").lastActivityAt(now.plusDays(3)).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(s1));

        // WHEN
        final BigDecimal days = calculator.computeMetric(AlertIndicator.INACTIVITY_DAYS, COURSE_ID);

        // THEN
        assertNotNull(days);
        assertEquals(new BigDecimal("0.00"), days);
    }

    @Test
    @DisplayName("getAvailableCourses: a null activity answer still keeps the roster courses")
    void getAvailableCourses_nullActivityNonNullRoster_returnsRosterCourses() {
        // GIVEN
        when(studentActivitySummaryRepository.findDistinctCourseIds()).thenReturn(null);
        when(cohortRosterRepository.findDistinctCourseIds()).thenReturn(List.of("CS-900"));

        // WHEN
        final List<String> courses = calculator.getAvailableCourses();

        // THEN
        assertNotNull(courses);
        assertEquals(1, courses.size());
        assertEquals("CS-900", courses.get(0));
    }

    @Test
    @DisplayName("computeMetric: three-arg overload with null indicator returns null")
    void computeMetric_threeArgNullIndicator_returnsNull() {
        // GIVEN

        // WHEN
        final BigDecimal result = calculator.computeMetric(null, COURSE_ID, 5);

        // THEN
        assertNull(result);
    }
}
