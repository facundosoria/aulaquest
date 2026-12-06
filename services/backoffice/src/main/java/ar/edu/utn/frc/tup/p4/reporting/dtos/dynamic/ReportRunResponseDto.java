package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** Result of running a dynamic report (US-15), one page of rows. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportRunResponseDto {

    /** Metrics computed, in column order. */
    @Builder.Default
    private List<ReportMetric> metrics = List.of();

    /** Dimensions the rows are grouped by. */
    @Builder.Default
    @JsonProperty("group_by")
    private List<ReportDimension> groupBy = List.of();

    /** Rows of the requested page. */
    @Builder.Default
    private List<ReportRowDto> rows = List.of();

    /** Requested metrics whose source contract is not available yet. */
    @Builder.Default
    @JsonProperty("unavailable_metrics")
    private List<ReportMetric> unavailableMetrics = List.of();

    /** Zero-based page returned. */
    private int page;

    /** Rows per page. */
    private int size;

    /** Total rows of the whole result, after the filters of the request. */
    @JsonProperty("total_elements")
    private long totalElements;

    /** Rows the engine computed before the filters: zero means a report without data. */
    @JsonProperty("unfiltered_elements")
    private long unfilteredElements;

    /** Freshness of the data behind this report (HU10), computed at read time. */
    private DataFreshnessDto freshness;
}
