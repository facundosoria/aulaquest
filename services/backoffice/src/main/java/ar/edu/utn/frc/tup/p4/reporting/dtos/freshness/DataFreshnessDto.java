package ar.edu.utn.frc.tup.p4.reporting.dtos.freshness;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Freshness of the data behind a report (HU10), included in every report
 * response. Computed at read time from the ingestion counters and PAR-23.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DataFreshnessDto {

    /**
     * Oldest last event among the report's sources that published: the report
     * holds every event up to this instant. Null when none of them published.
     */
    @JsonProperty("as_of")
    private OffsetDateTime asOf;

    /** True when any source exceeds PAR-23 or never published. */
    private boolean stale;

    /** Freshness threshold in minutes (PAR-23, 15 by default). */
    @JsonProperty("threshold_minutes")
    private int thresholdMinutes;

    /** One entry per source the report reads from, in the declared order. */
    private List<SourceFreshnessDto> sources;
}
