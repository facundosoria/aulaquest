package ar.edu.utn.frc.tup.p4.reporting.dtos.contracts;

import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * One card of the read contracts screen (S8, HT01): the registered contract of
 * a source theme joined with its live ingestion stats and freshness.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReadContractResponseDto {

    /** Source theme, e.g. "T03". */
    @JsonProperty("source_team")
    private String sourceTeam;

    /** Human readable name of the theme. */
    @JsonProperty("source_name")
    private String sourceName;

    /** Topic the events arrive on, or null while it is not defined. */
    private String topic;

    /** How the theme delivers its data. */
    private ContractMechanism mechanism;

    /** Agreed event types; empty when none is agreed yet. */
    @JsonProperty("event_types")
    private List<String> eventTypes;

    /** How far the agreement went. */
    @JsonProperty("contract_status")
    private ContractStatus contractStatus;

    /** Version of the agreed contract, or null while nothing is agreed. */
    @JsonProperty("contract_version")
    private String contractVersion;

    /** Freshness badge of the theme. */
    private FreshnessStatus freshness;

    /** Instant of the last event received, or null when none arrived yet. */
    @JsonProperty("last_event_at")
    private OffsetDateTime lastEventAt;

    /** Events processed for the first time. */
    @JsonProperty("events_processed")
    private long eventsProcessed;

    /** Duplicated events discarded by eventId. */
    @JsonProperty("duplicates_discarded")
    private long duplicatesDiscarded;

    /** Malformed events forwarded to the Dead Letter Topic. */
    @JsonProperty("dead_lettered")
    private long deadLettered;

    /** Minutes elapsed since the last event, or null when none arrived yet. */
    @JsonProperty("minutes_since_last_event")
    private Long minutesSinceLastEvent;

    /** PAR-23 threshold in minutes, or null without an ingestion row. */
    @JsonProperty("threshold_minutes")
    private Integer thresholdMinutes;
}
