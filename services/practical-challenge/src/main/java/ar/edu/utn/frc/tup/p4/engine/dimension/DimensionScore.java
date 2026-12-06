package ar.edu.utn.frc.tup.p4.engine.dimension;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;

/**
 * Raw score an {@link Evaluator} produces for its dimension, before
 * the profile's weights are applied. The aggregator turns a list of
 * these into the weighted {@link DimensionResult} list and quality.
 */
@Value
@Builder
public class DimensionScore {

    /**
     * The dimension this score is for.
     */
    private final DimensionType dimensionType;

    /**
     * Where the score comes from.
     */
    private final EvaluationSource source;

    /**
     * Lifecycle state of this score.
     */
    private final DimensionState state;

    /**
     * Score of the dimension on its own, 0-100. {@code null} unless
     * {@code state} is {@link DimensionState#COMPLETED}.
     */
    private final BigDecimal subScore;
}
