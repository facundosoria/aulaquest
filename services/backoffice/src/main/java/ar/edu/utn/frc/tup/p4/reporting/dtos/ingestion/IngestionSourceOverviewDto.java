package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * State of one source in the ingestion monitor. The period fields count what
 * happened between the from and to of the overview; the total_* fields are
 * the running totals since the source first published, as ingestion_counter
 * keeps them.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionSourceOverviewDto {

    /** Team that publishes the source. */
    @JsonProperty("source_team")
    @Schema(example = "T03")
    private String sourceTeam;

    /** Topic the source is read from. */
    @Schema(example = "challenges.events")
    private String topic;

    /** Logical name of its consumer. */
    private String consumer;

    /** Whether the Backoffice ingests the source. */
    private boolean enabled;

    /** Why it is not ingested; null when enabled. */
    @JsonProperty("disabled_reason")
    private IngestionDisabledReason disabledReason;

    /** State of the source in the period, see {@link IngestionSourceStatus}. */
    private IngestionSourceStatus status;

    /** State of its Kafka listener in the instance that answered. */
    private IngestionConnectionState connection;

    /** Partitions of the topic the listener holds in that instance. */
    @JsonProperty("assigned_partitions")
    private int assignedPartitions;

    /** Last accepted event ever; null when the source never published. */
    @JsonProperty("last_event_at")
    private OffsetDateTime lastEventAt;

    /** Last failure in the period; null when there was none. */
    @JsonProperty("last_failure_at")
    private OffsetDateTime lastFailureAt;

    /** Events accepted in the period. */
    @JsonProperty("events_processed")
    private long eventsProcessed;

    /** Failures recorded in the period, open and recovered. */
    private long failures;

    /** Failures of the period nothing recovered yet. */
    @JsonProperty("open_failures")
    private long openFailures;

    /** Failures of the period whose event was processed afterwards. */
    @JsonProperty("recovered_failures")
    private long recoveredFailures;

    /** Accepted events of the period by type, most frequent first. */
    @JsonProperty("event_types")
    @Builder.Default
    private List<EventTypeCountDto> eventTypes = List.of();

    /** Accepted events since the source first published. */
    @JsonProperty("total_processed")
    private long totalProcessed;

    /** Redeliveries discarded since then; not errors. */
    @JsonProperty("total_duplicates")
    private long totalDuplicates;

    /** Records sent to the DLT since then, including those before V155. */
    @JsonProperty("total_dead_lettered")
    private long totalDeadLettered;

    /** DLT records counted before V155: they have no failure row with their reason. */
    @JsonProperty("dead_lettered_without_detail")
    private long deadLetteredWithoutDetail;
}
