package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Events of one type a source had accepted within the period of the monitor.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventTypeCountDto {

    /** eventType of the envelope. */
    @JsonProperty("event_type")
    private String eventType;

    /** Accepted events of the type in the period, at least 1. */
    private long events;
}
