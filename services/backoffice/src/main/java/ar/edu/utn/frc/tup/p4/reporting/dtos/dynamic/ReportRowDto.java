package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.Map;

/** One row of a dynamic report result: a group and its metric values. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportRowDto {

    /** Value of each grouping dimension for this row. */
    @Builder.Default
    private Map<ReportDimension, String> dimensions = Map.of();

    /** Computed value of each requested metric for this row. */
    @Builder.Default
    private Map<ReportMetric, BigDecimal> values = Map.of();
}
