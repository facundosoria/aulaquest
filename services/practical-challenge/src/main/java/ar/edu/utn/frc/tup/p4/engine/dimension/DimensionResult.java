package ar.edu.utn.frc.tup.p4.engine.dimension;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;

/**
 * Final, weighted result of one dimension, as it appears in
 * {@link ar.edu.utn.frc.tup.p4.engine.EngineResult}. Unlike
 * {@link DimensionScore}, it already carries the profile's weight
 * (renormalized over the applicable dimensions) and the contribution
 * that weight produced towards the overall quality.
 */
@Value
@Builder(toBuilder = true)
public class DimensionResult {

    /**
     * The dimension this result is for.
     */
    private final DimensionType dimensionType;

    /**
     * Where the score comes from.
     */
    private final EvaluationSource source;

    /**
     * Lifecycle state of this dimension.
     */
    private final DimensionState state;

    /**
     * Score of the dimension on its own, 0-100. {@code null} unless
     * {@code state} is {@link DimensionState#COMPLETED}.
     */
    private final BigDecimal subScore;

    /**
     * Weight of this dimension, 0-100, after renormalizing over the
     * dimensions that apply to this solution's language. Zero for a
     * {@link DimensionState#NOT_APPLICABLE} dimension.
     */
    private final BigDecimal weight;

    /**
     * Amount this dimension added to the overall quality
     * ({@code subScore * weight / 100}, or zero once the correctness
     * cap excludes it). {@code null} while the quality itself cannot be
     * computed yet.
     */
    private final BigDecimal contribution;
}
