package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Bounds of one metric that a row must meet to stay in the result of a run.
 * A row without a value for the metric never meets a bound.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportRangeDto {

    /** Metric of the report the bounds apply to. */
    @NotNull(message = "each range needs its metric")
    @Schema(description = "Metric of the report the bounds apply to", example = "ACTIVE_STUDENTS")
    private ReportMetric metric;

    /** Lowest value kept, inclusive unless {@link #minExclusive}; null for none. */
    @Schema(description = "Lowest value kept; absent for no lower bound", example = "5")
    private BigDecimal min;

    /** Highest value kept, inclusive; null for none. */
    @Schema(description = "Highest value kept, inclusive; absent for no upper bound", example = "100")
    private BigDecimal max;

    /** True when the lowest value itself is left out: greater than, not equal. */
    @JsonProperty("min_exclusive")
    @Schema(description = "When true the row must be greater than min, not equal to it", defaultValue = "false")
    private Boolean minExclusive;
}
