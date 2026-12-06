package ar.edu.utn.frc.tup.p4.engine.aggregation;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of {@link QualityAggregator#aggregate}: the weighted view of
 * every dimension, plus the overall quality when it could be
 * determined.
 */
@Value
@Builder
public class AggregationOutcome {

    /**
     * Every dimension, weighted and capped as applicable.
     */
    private final List<DimensionResult> dimensionResults;

    /**
     * Overall quality, 0-100. {@code null} while a dynamic dimension
     * is still {@code PENDING_SANDBOX}.
     */
    private final BigDecimal quality;

    /**
     * Whether correctness fell below the profile's threshold, so the
     * other dimensions did not credit the quality. Only meaningful when
     * {@code quality} is not {@code null}.
     */
    private final boolean correctnessCapped;
}
