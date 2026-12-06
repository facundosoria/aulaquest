package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Counts for tab badges without downloading histories. */
@Getter
@AllArgsConstructor
public class AlertSummaryDto {
    /** Currently active threshold alerts. */
    @JsonProperty("active_alerts")
    private final long activeAlerts;
    /** Manual alerts already sent. */
    @JsonProperty("manual_alerts")
    private final long manualAlerts;
}
