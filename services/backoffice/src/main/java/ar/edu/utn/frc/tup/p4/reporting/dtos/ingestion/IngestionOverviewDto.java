package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Ingestion monitor over a period [from, to): the summary of every known
 * source and the state of each one. Every count of the summary is the sum of
 * the sources, so the two never disagree.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionOverviewDto {

    /** Start of the period, inclusive, in UTC. */
    private OffsetDateTime from;

    /** End of the period, exclusive, in UTC. */
    private OffsetDateTime to;

    /** Instant the overview was computed, in UTC. */
    @JsonProperty("generated_at")
    private OffsetDateTime generatedAt;

    /** Known sources, enabled or not. */
    @JsonProperty("sources_total")
    private int sourcesTotal;

    /** Sources ACTIVE in the period. */
    @JsonProperty("sources_active")
    private int sourcesActive;

    /** Sources IDLE in the period. */
    @JsonProperty("sources_idle")
    private int sourcesIdle;

    /** Sources FAILING in the period. */
    @JsonProperty("sources_failing")
    private int sourcesFailing;

    /** Sources DISCONNECTED. */
    @JsonProperty("sources_disconnected")
    private int sourcesDisconnected;

    /** Sources DISABLED. */
    @JsonProperty("sources_disabled")
    private int sourcesDisabled;

    /** Events accepted in the period by every source. */
    @JsonProperty("events_processed")
    private long eventsProcessed;

    /** Failures recorded in the period by every source. */
    private long failures;

    /** Failures of the period nothing recovered yet: what needs attention. */
    @JsonProperty("open_failures")
    private long openFailures;

    /** Failures of the period whose event was processed afterwards. */
    @JsonProperty("recovered_failures")
    private long recoveredFailures;

    /**
     * failures / (events_processed + failures) of the period, from 0 to 1 with
     * 4 decimals. Null when the period had neither: no rate can be computed,
     * which is not the same as a rate of 0.
     */
    @JsonProperty("error_rate")
    @Schema(nullable = true, example = "0.0125")
    private BigDecimal errorRate;

    /** Last accepted event of any source ever; null when none published. */
    @JsonProperty("last_processed_at")
    private OffsetDateTime lastProcessedAt;

    /** State of each known source, in the catalog order. */
    @Builder.Default
    private List<IngestionSourceOverviewDto> sources = List.of();
}
