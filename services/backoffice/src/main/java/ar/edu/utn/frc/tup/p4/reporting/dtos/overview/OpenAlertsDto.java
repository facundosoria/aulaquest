package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * Alerts still active. They name no student, so they are always shown:
 * no open alerts is a real zero.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OpenAlertsDto {

    /** Always AVAILABLE. */
    private OverviewStatus status;

    /** Active alerts. */
    private long total;

    /** Active alerts per indicator; indicators without alerts are absent. */
    @JsonProperty("by_indicator")
    @Builder.Default
    private Map<AlertIndicator, Long> byIndicator = Map.of();
}
