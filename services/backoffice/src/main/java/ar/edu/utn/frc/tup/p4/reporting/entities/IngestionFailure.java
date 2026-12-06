package ar.edu.utn.frc.tup.p4.reporting.entities;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Record a reporting consumer could not ingest (ingestion monitor, V155): sent
 * to the DLT, or skipped after its processing retries ran out. The payload is
 * never kept: the DLT holds the record, and some topics carry student data.
 */
@Entity
@Table(name = "ingestion_failure", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class IngestionFailure {

    /** Column length of the failure detail. */
    public static final int DETAIL_LENGTH = 500;

    /** Column length of the envelope identifiers and the consumer name. */
    private static final int NAME_LENGTH = 100;

    /** Column length of the topic and the record key. */
    private static final int KEY_LENGTH = 150;

    /** Column length of the source team code. */
    private static final int SOURCE_TEAM_LENGTH = 50;

    /** Column length of the stage and status names. */
    private static final int STATE_LENGTH = 20;

    /** Column length of the reason code. */
    private static final int REASON_LENGTH = 40;

    /** Unique identifier of the row. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Team that publishes the topic, e.g. T02 or T03. */
    @Column(name = "source_team", nullable = false, updatable = false, length = SOURCE_TEAM_LENGTH)
    private String sourceTeam;

    /** Topic the record was read from. */
    @Column(name = "topic", nullable = false, updatable = false, length = KEY_LENGTH)
    private String topic;

    /** Kafka partition of the record. */
    @Column(name = "kafka_partition", nullable = false, updatable = false)
    private int kafkaPartition;

    /** Kafka offset of the record within its partition. */
    @Column(name = "kafka_offset", nullable = false, updatable = false)
    private long kafkaOffset;

    /** Kafka key of the record, null when it had none. */
    @Column(name = "record_key", updatable = false, length = KEY_LENGTH)
    private String recordKey;

    /** eventId of the envelope, null when it could not be read. */
    @Column(name = "event_id", updatable = false, length = NAME_LENGTH)
    private String eventId;

    /** eventType of the envelope, null when it could not be read. */
    @Column(name = "event_type", updatable = false, length = NAME_LENGTH)
    private String eventType;

    /** producer of the envelope, null when it could not be read. */
    @Column(name = "producer", updatable = false, length = NAME_LENGTH)
    private String producer;

    /** Organization resolved for the record; null when unresolved. */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    /** Logical name of the consumer that rejected the record. */
    @Column(name = "consumer", nullable = false, updatable = false, length = NAME_LENGTH)
    private String consumer;

    /** Step where the record failed, always the stage of {@link #reasonCode}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, updatable = false, length = STATE_LENGTH)
    private IngestionFailureStage stage;

    /** Why the record failed. */
    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", nullable = false, updatable = false, length = REASON_LENGTH)
    private IngestionFailureReason reasonCode;

    /** Safe diagnostic (class, field path, position, SQLState). */
    @Column(name = "detail", updatable = false, length = DETAIL_LENGTH)
    private String detail;

    /** Whether the record went to the DLT and was counted in ingestion_counter. */
    @Column(name = "dead_lettered", nullable = false, updatable = false)
    private boolean deadLettered;

    /** Deliveries made before giving up. */
    @Column(name = "attempts", nullable = false, updatable = false)
    private int attempts;

    /** FAILED until the same event is processed, then RECOVERED. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATE_LENGTH)
    private IngestionFailureStatus status;

    /** Instant the failure was recorded. */
    @Column(name = "failed_at", nullable = false, updatable = false)
    private OffsetDateTime failedAt;

    /** Instant the same event was processed afterwards; null while FAILED. */
    @Column(name = "recovered_at")
    private OffsetDateTime recoveredAt;

    /**
     * Stamps the failure instant in UTC and the FAILED status when the
     * recorder did not set them.
     */
    @PrePersist
    void stampDefaults() {
        if (failedAt == null) {
            failedAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (status == null) {
            status = IngestionFailureStatus.FAILED;
        }
    }
}
