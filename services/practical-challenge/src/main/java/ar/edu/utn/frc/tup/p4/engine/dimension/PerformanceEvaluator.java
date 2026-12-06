package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Scores performance from the runner's per-case execution time,
 * classified into fast/normal/slow/timed-out buckets with a tolerance
 * margin at each boundary so a case just over the ideal threshold is
 * not penalized as harshly as one well past it. Memory is not measured:
 * the sandbox does not report it, so the score depends on time only.
 */
@NoArgsConstructor
@Slf4j
public final class PerformanceEvaluator implements Evaluator {

    /**
     * Decimal places kept in the score.
     */
    private static final int SCALE = 2;

    /**
     * Execution time, in milliseconds, at or under which a case is
     * considered fast.
     */
    private static final long TIME_FAST_MS = 200;

    /**
     * Execution time, in milliseconds, at or under which a case is
     * considered within a normal range.
     */
    private static final long TIME_NORMAL_MS = 800;

    /**
     * Execution time, in milliseconds, at or under which a case is
     * considered slow but acceptable.
     */
    private static final long TIME_SLOW_MS = 2000;

    /**
     * Margin, in milliseconds, added to every time threshold before a
     * case is pushed into the next, worse bucket.
     */
    private static final long TIME_TOLERANCE_MS = 100;

    /**
     * Score awarded to a case in the fast bucket.
     */
    private static final BigDecimal SCORE_FAST = BigDecimal.valueOf(100);

    /**
     * Score awarded to a case in the normal bucket.
     */
    private static final BigDecimal SCORE_NORMAL = BigDecimal.valueOf(75);

    /**
     * Score awarded to a case in the slow bucket.
     */
    private static final BigDecimal SCORE_SLOW = BigDecimal.valueOf(40);

    /**
     * Score awarded to a case that timed out or fell past every
     * bucket.
     */
    private static final BigDecimal SCORE_TIMED_OUT = BigDecimal.ZERO;

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionType dimensionType() {
        return DimensionType.PERFORMANCE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public EvaluationSource source() {
        return EvaluationSource.SANDBOX;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionScore evaluate(EvaluationContext context) {
        RunnerResult runnerResult = context.getRunnerResult();
        if (runnerResult == null) {
            return DimensionScore.builder()
                    .dimensionType(DimensionType.PERFORMANCE)
                    .source(EvaluationSource.SANDBOX)
                    .state(DimensionState.PENDING_SANDBOX)
                    .build();
        }
        if (!runnerResult.isPerformanceApplicable() || hasUnknownTime(runnerResult.getCases())) {
            log.warn("Performance not scored: {} case(s) reported no execution time, so it does not apply",
                    runnerResult.getCases().stream().filter(this::isTimeMissing).count());
            return DimensionScore.builder()
                    .dimensionType(DimensionType.PERFORMANCE)
                    .source(EvaluationSource.SANDBOX)
                    .state(DimensionState.NOT_APPLICABLE)
                    .build();
        }
        return DimensionScore.builder()
                .dimensionType(DimensionType.PERFORMANCE)
                .source(EvaluationSource.SANDBOX)
                .state(DimensionState.COMPLETED)
                .subScore(averageCaseScore(runnerResult.getCases()))
                .build();
    }

    private boolean hasUnknownTime(List<CaseResult> cases) {
        return cases.stream().anyMatch(this::isTimeMissing);
    }

    private boolean isTimeMissing(CaseResult caseResult) {
        return caseResult.isTimeUnknown() && !caseResult.isTimedOut();
    }

    private BigDecimal averageCaseScore(List<CaseResult> cases) {
        if (cases.isEmpty()) {
            return BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal total = cases.stream().map(this::caseScore).reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(cases.size()), SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal caseScore(CaseResult caseResult) {
        if (caseResult.isTimedOut()) {
            return SCORE_TIMED_OUT;
        }
        long time = caseResult.getExecutionTimeMs();
        if (time <= TIME_FAST_MS + TIME_TOLERANCE_MS) {
            return SCORE_FAST;
        }
        if (time <= TIME_NORMAL_MS + TIME_TOLERANCE_MS) {
            return SCORE_NORMAL;
        }
        if (time <= TIME_SLOW_MS + TIME_TOLERANCE_MS) {
            return SCORE_SLOW;
        }
        return SCORE_TIMED_OUT;
    }
}
