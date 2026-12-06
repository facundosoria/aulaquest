package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure domain academic risk classification engine.
 * Evaluates risk levels with canonical precedence rules.
 */
@Component
@NoArgsConstructor
public final class AcademicRiskClassifier {

    /** Factor descriptor for inactivity exceeding 10 days. */
    public static final String FACTOR_INACTIVITY_RED = "INACTIVITY_GT_10_DAYS";

    /** Factor descriptor for inactivity between 5 and 10 days. */
    public static final String FACTOR_INACTIVITY_YELLOW = "INACTIVITY_5_TO_10_DAYS";

    /** Factor descriptor for failure rate strictly greater than 60%. */
    public static final String FACTOR_FAILURE_RATE_RED = "FAILURE_RATE_GT_60";

    /** Factor descriptor for failure rate between 40% and 60%. */
    public static final String FACTOR_FAILURE_RATE_YELLOW = "FAILURE_RATE_40_TO_60";

    /** Factor descriptor for approval rate >= 70%. */
    public static final String FACTOR_APPROVAL_RATE_GREEN = "APPROVAL_RATE_GE_70";

    /** Factor descriptor for insufficient sample. */
    public static final String FACTOR_INSUFFICIENT_SAMPLE = "INSUFFICIENT_SAMPLE";

    /** Factor descriptor when lives exhausted condition is met. */
    public static final String FACTOR_LIVES_EXHAUSTED = "LIVES_EXHAUSTED";

    /** Factor descriptor for moderate performance gaps (Rule R-1). */
    public static final String FACTOR_MODERATE_GAP = "MODERATE_PERFORMANCE_GAP";

    /** Multiplier constant to compute percentage rates. */
    private static final double PERCENTAGE_MULTIPLIER = 100.0;

    // US-11 rates are over challenges, not attempts: the settled ones (passed
    // or failed with no attempts left). A challenge still open is not in the
    // sample, and the minimum of R-2 counts settled challenges too.
    /**
     * Evaluates student metrics and returns the risk classification.
     *
     * @param metrics student activity metrics
     * @param properties threshold configuration
     * @param now reference evaluation instant
     * @return evaluation result with risk level and factors
     */
    public RiskEvaluationResult classify(StudentRiskMetrics metrics, RiskProperties properties, OffsetDateTime now) {
        validateInputs(metrics, properties, now);

        Duration inactivity = calculateInactivity(metrics, now);
        int passed = metrics.getChallengesPassed() != null ? metrics.getChallengesPassed() : 0;
        int failed = metrics.getChallengesFailed() != null ? metrics.getChallengesFailed() : 0;
        int settled = passed + failed;
        int livesExhausted = metrics.getLivesExhausted() != null ? metrics.getLivesExhausted() : 0;

        boolean hasMinAttempts = settled >= properties.getMinAttempts();
        double failureRate = hasMinAttempts && settled > 0 ? (failed * PERCENTAGE_MULTIPLIER) / settled : 0.0;
        double approvalRate = hasMinAttempts && settled > 0 ? (passed * PERCENTAGE_MULTIPLIER) / settled : 0.0;

        RiskEvaluationResult redResult = checkRedRisk(inactivity, hasMinAttempts, failureRate, livesExhausted, properties);
        if (redResult != null) {
            return redResult;
        }

        RiskEvaluationResult yellowResult = checkYellowRisk(inactivity, hasMinAttempts, failureRate, properties);
        if (yellowResult != null) {
            return yellowResult;
        }

        return evaluateGreenAndIntermediateRisk(hasMinAttempts, approvalRate, properties);
    }

    private void validateInputs(StudentRiskMetrics metrics, RiskProperties properties, OffsetDateTime now) {
        if (metrics == null) {
            throw new IllegalArgumentException("Metrics must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("Properties must not be null");
        }
        if (now == null) {
            throw new IllegalArgumentException("Reference instant 'now' must not be null");
        }
    }

    private RiskEvaluationResult checkRedRisk(Duration inactivity, boolean hasMinAttempts,
                                              double failureRate, int livesExhausted,
                                              RiskProperties properties) {
        Duration redInactivity = Duration.ofDays(properties.getRedInactivityDays());
        boolean isRedInactivity = inactivity.compareTo(redInactivity) > 0;

        List<String> redFactors = new ArrayList<>();
        if (isRedInactivity) {
            redFactors.add(FACTOR_INACTIVITY_RED);
        }
        if (hasMinAttempts && failureRate > properties.getRedFailureRate()) {
            redFactors.add(FACTOR_FAILURE_RATE_RED);
        }
        if (properties.isLivesExhaustedEnabled() && livesExhausted > 0) {
            redFactors.add(FACTOR_LIVES_EXHAUSTED);
        }

        if (!redFactors.isEmpty()) {
            return RiskEvaluationResult.builder()
                    .riskLevel(RiskLevel.RED)
                    .riskFactors(redFactors)
                    .build();
        }
        return null;
    }

    private RiskEvaluationResult checkYellowRisk(Duration inactivity, boolean hasMinAttempts,
                                                 double failureRate, RiskProperties properties) {
        Duration yellowInactivity = Duration.ofDays(properties.getYellowInactivityDays());
        Duration redInactivity = Duration.ofDays(properties.getRedInactivityDays());
        boolean isYellowInactivity = inactivity.compareTo(yellowInactivity) >= 0
                && inactivity.compareTo(redInactivity) <= 0;

        List<String> yellowFactors = new ArrayList<>();
        if (isYellowInactivity) {
            yellowFactors.add(FACTOR_INACTIVITY_YELLOW);
        }
        if (hasMinAttempts && failureRate >= properties.getYellowFailureRate()
                && failureRate <= properties.getRedFailureRate()) {
            yellowFactors.add(FACTOR_FAILURE_RATE_YELLOW);
        }

        if (!yellowFactors.isEmpty()) {
            if (!hasMinAttempts) {
                yellowFactors.add(FACTOR_INSUFFICIENT_SAMPLE);
            }
            return RiskEvaluationResult.builder()
                    .riskLevel(RiskLevel.YELLOW)
                    .riskFactors(yellowFactors)
                    .build();
        }
        return null;
    }

    private RiskEvaluationResult evaluateGreenAndIntermediateRisk(boolean hasMinAttempts,
                                                                 double approvalRate,
                                                                 RiskProperties properties) {
        if (hasMinAttempts && approvalRate >= properties.getGreenApprovalRate()) {
            return RiskEvaluationResult.builder()
                    .riskLevel(RiskLevel.GREEN)
                    .riskFactors(List.of(FACTOR_APPROVAL_RATE_GREEN))
                    .build();
        }

        if (!hasMinAttempts) {
            return RiskEvaluationResult.builder()
                    .riskLevel(RiskLevel.GREEN)
                    .riskFactors(List.of(FACTOR_INSUFFICIENT_SAMPLE))
                    .build();
        }

        return RiskEvaluationResult.builder()
                .riskLevel(RiskLevel.YELLOW)
                .riskFactors(List.of(FACTOR_MODERATE_GAP))
                .build();
    }

    /**
     * Calculates duration of inactivity relative to reference instant.
     *
     * @param metrics student metrics
     * @param now current instant
     * @return duration of inactivity
     */
    public Duration calculateInactivity(StudentRiskMetrics metrics, OffsetDateTime now) {
        OffsetDateTime baseline = metrics.getLastActivityAt();
        if (baseline == null) {
            baseline = metrics.getEnrolledAt();
        }
        if (baseline == null) {
            return Duration.ZERO;
        }
        Duration duration = Duration.between(baseline, now);
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
