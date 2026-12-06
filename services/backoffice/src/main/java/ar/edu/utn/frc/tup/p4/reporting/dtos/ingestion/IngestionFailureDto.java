package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A record a reporting consumer could not ingest, as the ingestion monitor
 * lists it (V155). The payload is never exposed: it is not stored.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Registro que un consumidor de reporting no pudo ingerir. No expone el payload.")
public class IngestionFailureDto {

    /** Row of the failure. */
    private UUID id;

    /** Team that publishes the topic. */
    @JsonProperty("source_team")
    @Schema(example = "T03")
    private String sourceTeam;

    /** Topic the record was read from. */
    @Schema(example = "challenges.events")
    private String topic;

    /** Kafka partition of the record. */
    private int partition;

    /** Kafka offset of the record. */
    private long offset;

    /** Kafka key of the record, null when it had none. */
    @JsonProperty("record_key")
    private String recordKey;

    /** eventId of the envelope, null when it could not be read. */
    @JsonProperty("event_id")
    private String eventId;

    /** eventType of the envelope, null when it could not be read. */
    @JsonProperty("event_type")
    private String eventType;

    /** producer of the envelope, null when it could not be read. */
    private String producer;

    /** Logical name of the consumer. */
    private String consumer;

    /** Step where the record failed. */
    private IngestionFailureStage stage;

    /** Why the record failed. */
    @JsonProperty("reason_code")
    private IngestionFailureReason reasonCode;

    /** Parser or exception message, up to 500 characters; may be null. */
    private String detail;

    /** Whether the record was sent to the DLT. */
    @JsonProperty("dead_lettered")
    private boolean deadLettered;

    /** Deliveries made before giving up. */
    private int attempts;

    /** FAILED or RECOVERED. */
    private IngestionFailureStatus status;

    /** Instant the failure was recorded. */
    @JsonProperty("failed_at")
    private OffsetDateTime failedAt;

    /** Instant the same event was processed afterwards; null while FAILED. */
    @JsonProperty("recovered_at")
    private OffsetDateTime recoveredAt;
}
