package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Scores weighted grading-job correctness, or passing share for legacy
 * runner results. It is the most important dimension: the aggregator
 * caps the others when it falls below the profile's threshold.
 */
@NoArgsConstructor
public final class CorrectnessEvaluator implements Evaluator {

    /**
     * Highest possible correctness score.
     */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /**
     * Decimal places kept in the score.
     */
    private static final int SCALE = 2;

    /**
     * {@inheritDoc}
     */
    @Override
    public DimensionType dimensionType() {
        return DimensionType.CORRECTNESS;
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
                    .dimensionType(DimensionType.CORRECTNESS)
                    .source(EvaluationSource.SANDBOX)
                    .state(DimensionState.PENDING_SANDBOX)
                    .build();
        }
        return DimensionScore.builder()
                .dimensionType(DimensionType.CORRECTNESS)
                .source(EvaluationSource.SANDBOX)
                .state(DimensionState.COMPLETED)
                .subScore(passedShareOf(runnerResult))
                .build();
    }

    private BigDecimal passedShareOf(RunnerResult runnerResult) {
        if (runnerResult.getCorrectnessScore() != null) {
            return runnerResult.getCorrectnessScore();
        }
        int total = runnerResult.totalCount();
        if (total == 0) {
            return BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(runnerResult.passedCount())
                .multiply(MAX_SCORE)
                .divide(BigDecimal.valueOf(total), SCALE, RoundingMode.HALF_UP);
    }
}
