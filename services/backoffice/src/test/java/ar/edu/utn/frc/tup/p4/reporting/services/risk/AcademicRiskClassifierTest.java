package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class AcademicRiskClassifierTest {

    private static final OffsetDateTime REFERENCE_NOW = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    private AcademicRiskClassifier classifier;
    private RiskProperties properties;

    @BeforeEach
    void setUp() {
        classifier = new AcademicRiskClassifier();
        properties = new RiskProperties();
    }

    @Test
    @DisplayName("Case 1 - Inactivity limit RED: 10 days + 1 hour inactive (> 10 days) -> RED with INACTIVITY_GT_10_DAYS")
    void evaluate_inactivityLimitRed_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(10).minusHours(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_RED));
    }

    @Test
    @DisplayName("Case 2 - Inactivity limit YELLOW: exactly 5 days inactive -> YELLOW with INACTIVITY_5_TO_10_DAYS")
    void evaluate_inactivityLimitYellow_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(5))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_YELLOW));
    }

    @Test
    @DisplayName("Inactivity boundary: exactly 10 days 0 hours -> YELLOW (upper boundary of 5-10 days)")
    void evaluate_inactivityBoundaryTenDays_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(10))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_YELLOW));
    }

    @Test
    @DisplayName("Inactivity boundary: exactly 4 days inactive -> GREEN (below yellow threshold of 5 days)")
    void evaluate_inactivityBoundaryFourDays_returnsGreen() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(4))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }

    @Test
    @DisplayName("Case 3 - Failure rate limit RED: 100 attempts, 61 failed (61% > 60%) -> RED with FAILURE_RATE_GT_60")
    void evaluate_failureRateLimitRed_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(39)
                .challengesFailed(61)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_RED));
    }

    @Test
    @DisplayName("Failure rate boundary: 100 attempts, 60 failed (60% <= 60%) -> YELLOW (upper boundary of 40-60%)")
    void evaluate_failureRateBoundarySixtyPercent_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(40)
                .challengesFailed(60)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_YELLOW));
    }

    @Test
    @DisplayName("Case 4 - Failure rate limit YELLOW: 100 attempts, 40 failed (40% >= 40%) -> YELLOW with FAILURE_RATE_40_TO_60")
    void evaluate_failureRateLimitYellow_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(60)
                .challengesFailed(40)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_YELLOW));
    }

    @Test
    @DisplayName("Failure rate boundary: 100 attempts, 39 failed (39% < 40%, 61% passed < 70%) -> YELLOW with MODERATE_PERFORMANCE_GAP")
    void evaluate_failureRateBoundaryThirtyNinePercent_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(61)
                .challengesFailed(39)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_MODERATE_GAP));
    }

    @Test
    @DisplayName("Case 5 - Approval rate limit GREEN: 100 attempts, 70 passed (70% >= 70%) -> GREEN with APPROVAL_RATE_GE_70")
    void evaluate_approvalRateLimitGreen_returnsGreen() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(70)
                .challengesFailed(30)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }

    @Test
    @DisplayName("Approval rate boundary: 100 attempts, 69 passed (69% < 70%, 31% failed < 40%) -> YELLOW with MODERATE_PERFORMANCE_GAP")
    void evaluate_approvalRateBoundarySixtyNinePercent_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(100)
                .challengesPassed(69)
                .challengesFailed(31)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_MODERATE_GAP));
    }

    @Test
    @DisplayName("Case 6 (Rule R-1) - Intermediate gap: 3 attempts, 2 passed (67% approval, 33% fail), 2 days inactive -> YELLOW with MODERATE_PERFORMANCE_GAP")
    void evaluate_intermediateGapRuleR1_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(3)
                .challengesPassed(2)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(2))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_MODERATE_GAP));
    }

    @Test
    @DisplayName("Case 7 (Rule R-2) - Below min attempts: 2 attempts, 0 passed, 1 day inactive -> GREEN with INSUFFICIENT_SAMPLE")
    void evaluate_belowMinAttemptsRuleR2_returnsGreen() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(2)
                .challengesPassed(0)
                .challengesFailed(2)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
    }

    @Test
    @DisplayName("Rule R-2 boundary: 1 attempt (failed) -> GREEN with INSUFFICIENT_SAMPLE (no rates evaluated)")
    void evaluate_oneAttemptFailed_returnsGreenInsufficientSample() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(1)
                .challengesPassed(0)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
    }

    @Test
    @DisplayName("Case 8 (Rule R-2) - At min attempts: 3 attempts, 1 passed, 2 failed (67% fail) -> RED with FAILURE_RATE_GT_60")
    void evaluate_atMinAttemptsRuleR2_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(3)
                .challengesPassed(1)
                .challengesFailed(2)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_RED));
    }

    @Test
    @DisplayName("Case 9 (Precedence) - 10 attempts (90% passed) but 14 days inactive -> Inactivity wins -> RED")
    void evaluate_precedenceInactivityWins_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(10)
                .challengesPassed(9)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(14))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_RED));
    }

    @Test
    @DisplayName("Case 10 (Taiga Scenario 1) - 5 attempts (40% passed / 60% fail), 14 days inactive -> RED")
    void evaluate_taigaScenario1_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(2)
                .challengesFailed(3)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(14))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_RED));
    }

    @Test
    @DisplayName("Case 11 (Taiga Scenario 2) - 5 attempts (80% passed / 20% fail), 7 days inactive -> YELLOW")
    void evaluate_taigaScenario2_returnsYellow() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(7))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_YELLOW));
    }

    @Test
    @DisplayName("Case 12 (Taiga Scenario 3) - 5 attempts (80% passed / 20% fail), 1 day inactive -> GREEN")
    void evaluate_taigaScenario3_returnsGreen() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }

    @Test
    @DisplayName("Lives exhausted flag - when enabled and lives exhausted > 0, returns RED")
    void evaluate_livesExhaustedEnabled_returnsRed() {
        // GIVEN
        properties.setLivesExhaustedEnabled(true);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(5)
                .challengesFailed(0)
                .livesExhausted(2)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_LIVES_EXHAUSTED));
    }

    @Test
    @DisplayName("Lives exhausted flag - when disabled and lives exhausted > 0, does not trigger RED")
    void evaluate_livesExhaustedDisabled_doesNotTriggerRed() {
        // GIVEN
        properties.setLivesExhaustedEnabled(false);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(5)
                .challengesFailed(0)
                .livesExhausted(2)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
    }

    @Test
    @DisplayName("Baseline fallback - when lastActivityAt is null, uses enrolledAt")
    void evaluate_nullLastActivityAt_usesEnrolledAt() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(0)
                .challengesPassed(0)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(null)
                .enrolledAt(REFERENCE_NOW.minusDays(15))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_RED));
    }

    @Test
    @DisplayName("Baseline fallback - when both lastActivityAt and enrolledAt are null, defaults to zero Duration inactivity")
    void evaluate_nullBaselines_defaultsToZeroInactivity() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(0)
                .lastActivityAt(null)
                .enrolledAt(null)
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
        assertEquals(Duration.ZERO, classifier.calculateInactivity(metrics, REFERENCE_NOW));
    }

    @Test
    @DisplayName("Null arguments throw IllegalArgumentException")
    void evaluate_nullArguments_throwException() {
        StudentRiskMetrics metrics = StudentRiskMetrics.builder().build();
        assertThrows(IllegalArgumentException.class, () -> classifier.classify(null, properties, REFERENCE_NOW));
        assertThrows(IllegalArgumentException.class, () -> classifier.classify(metrics, null, REFERENCE_NOW));
        assertThrows(IllegalArgumentException.class, () -> classifier.classify(metrics, properties, null));
    }

    @Test
    @DisplayName("RiskEvaluationResult - getJoinedRiskFactors formatting")
    void riskEvaluationResult_getJoinedRiskFactors() {
        RiskEvaluationResult empty = RiskEvaluationResult.builder().build();
        assertNull(empty.getJoinedRiskFactors());

        RiskEvaluationResult single = RiskEvaluationResult.builder()
                .riskFactors(new java.util.ArrayList<>(java.util.List.of("FACTOR_A")))
                .build();
        assertEquals("FACTOR_A", single.getJoinedRiskFactors());

        RiskEvaluationResult multiple = RiskEvaluationResult.builder()
                .riskFactors(new java.util.ArrayList<>(java.util.List.of("FACTOR_A", "FACTOR_B")))
                .build();
        assertEquals("FACTOR_A,FACTOR_B", multiple.getJoinedRiskFactors());
    }

    @Test
    @DisplayName("Null attempts are treated as zero and produce GREEN insufficient sample")
    void evaluate_nullAttempts_returnsGreenInsufficientSample() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(null)
                .challengesPassed(0)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
    }

    @Test
    @DisplayName("Below min attempts with yellow inactivity adds INSUFFICIENT_SAMPLE to the factors")
    void evaluate_insufficientSampleWithYellowInactivity_addsInsufficientSampleFactor() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(1)
                .challengesPassed(0)
                .challengesFailed(1)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(5))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INACTIVITY_YELLOW));
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
    }

    @Test
    @DisplayName("Lives exhausted enabled but zero does not trigger RED")
    void evaluate_livesExhaustedEnabledButZero_doesNotTriggerRed() {
        // GIVEN
        properties.setLivesExhaustedEnabled(true);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(5)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }

    @Test
    @DisplayName("Future last activity yields zero inactivity")
    void calculateInactivity_futureActivity_returnsZero() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(0)
                .challengesPassed(0)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.plusDays(1))
                .build();

        // WHEN
        Duration inactivity = classifier.calculateInactivity(metrics, REFERENCE_NOW);

        // THEN
        assertEquals(Duration.ZERO, inactivity);
    }

    @Test
    @DisplayName("Zero min attempts treats zero attempts as evaluable and keeps rates at zero")
    void evaluate_zeroMinAttemptsAndZeroAttempts_keepsRatesAtZero() {
        // GIVEN
        properties.setMinAttempts(0);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(0)
                .challengesPassed(0)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.YELLOW, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_MODERATE_GAP));
    }

    @Test
    @DisplayName("calculateInactivity: last activity exactly at now yields zero inactivity")
    void calculateInactivity_activityEqualsNow_returnsZero() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .lastActivityAt(REFERENCE_NOW)
                .build();

        // WHEN
        Duration inactivity = classifier.calculateInactivity(metrics, REFERENCE_NOW);

        // THEN
        assertEquals(Duration.ZERO, inactivity);
    }

    @Test
    @DisplayName("Null livesExhausted is treated as zero and does not trigger RED when enabled")
    void evaluate_livesExhaustedNull_treatedAsZero() {
        // GIVEN
        properties.setLivesExhaustedEnabled(true);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(5)
                .challengesPassed(5)
                .challengesFailed(0)
                .livesExhausted(null)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }

    @Test
    @DisplayName("Failed count above attempts yields a failure rate over 100% and RED")
    void evaluate_failedGreaterThanAttempts_returnsRed() {
        // GIVEN
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(3)
                .challengesPassed(0)
                .challengesFailed(5)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_RED));
    }

    @Test
    @DisplayName("Customized failure rate boundaries move the RED threshold")
    void evaluate_customFailureRateBoundaries_movesRedThreshold() {
        // GIVEN
        properties.setYellowFailureRate(10.0);
        properties.setRedFailureRate(20.0);
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(10)
                .challengesPassed(7)
                .challengesFailed(3)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.RED, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_FAILURE_RATE_RED));
    }

    @Test
    @DisplayName("Null challenge counters are no settled challenge: the sample is insufficient, whatever the attempts")
    void evaluate_nullChallengeCounters_insufficientSample() {
        // GIVEN: three attempts, but no challenge settled yet
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(3)
                .challengesPassed(null)
                .challengesFailed(null)
                .livesExhausted(null)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_INSUFFICIENT_SAMPLE));
    }

    @Test
    @DisplayName("Failed attempts that ended in a pass do not count: the rates are over settled challenges")
    void evaluate_retriesEndingInPasses_returnsGreen() {
        // GIVEN: 9 attempts, 6 of them failed, but every challenge ended passed
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(9)
                .passed(3)
                .failed(6)
                .challengesPassed(3)
                .challengesFailed(0)
                .livesExhausted(0)
                .lastActivityAt(REFERENCE_NOW.minusDays(1))
                .build();

        // WHEN
        RiskEvaluationResult result = classifier.classify(metrics, properties, REFERENCE_NOW);

        // THEN: per attempt it would be 67 % failure and RED
        assertEquals(RiskLevel.GREEN, result.getRiskLevel());
        assertTrue(result.getRiskFactors().contains(AcademicRiskClassifier.FACTOR_APPROVAL_RATE_GREEN));
    }
}
