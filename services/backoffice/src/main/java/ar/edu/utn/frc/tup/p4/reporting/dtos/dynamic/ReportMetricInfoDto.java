package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Entry of the metric catalog (US-15): metric, source and availability. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "A metric of the allow-list with its source and availability")
public class ReportMetricInfoDto {

    /** The metric, as accepted in a report configuration. */
    private ReportMetric metric;

    /** Theme that supplies the data, e.g. T03 (T12 is this Backoffice). */
    @JsonProperty("source_team")
    private String sourceTeam;

    /** Whether the metric can be used today. */
    private MetricAvailability availability;

    /** Caveat the user should know, or null when there is none. */
    private String note;
}
