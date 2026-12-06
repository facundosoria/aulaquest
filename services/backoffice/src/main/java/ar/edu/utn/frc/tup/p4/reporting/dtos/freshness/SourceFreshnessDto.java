package ar.edu.utn.frc.tup.p4.reporting.dtos.freshness;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/** Freshness of one source theme a report reads from (HU10). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SourceFreshnessDto {

    /** Source theme, e.g. "T03". */
    @JsonProperty("source_team")
    private String sourceTeam;

    /** FRESH, STALE, or NO_EVENTS when the theme never published. */
    private FreshnessStatus status;

    /** Instant of the last event received, or null when none arrived yet. */
    @JsonProperty("last_event_at")
    private OffsetDateTime lastEventAt;

    /** Minutes elapsed since the last event, or null when none arrived yet. */
    @JsonProperty("minutes_since_last_event")
    private Long minutesSinceLastEvent;
}
