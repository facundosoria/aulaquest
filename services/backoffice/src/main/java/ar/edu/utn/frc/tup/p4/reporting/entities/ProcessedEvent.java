package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Event already processed by one of the Kafka consumers (US-08 T1).
 * One row per consumer and eventId: the unique constraint is what makes a
 * redelivery of the same envelope a no-op.
 */
@Entity
@Table(
        name = "processed_event",
        schema = "reporting",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_processed_event_org_consumer_event",
                columnNames = {"organization_id", "consumer", "event_id"}))
@Getter
@Setter
@NoArgsConstructor
public class ProcessedEvent {

    /** Column length of the consumer name and the envelope identifiers. */
    private static final int NAME_LENGTH = 100;

    /** Column length of the topic and the aggregate key. */
    private static final int KEY_LENGTH = 150;

    /** Unique identifier of the row. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Logical name of the consumer that processed the event. */
    @Column(name = "consumer", nullable = false, length = NAME_LENGTH)
    private String consumer;

    /** eventId carried by the envelope. */
    @Column(name = "event_id", nullable = false, length = NAME_LENGTH)
    private String eventId;

    /** Organization of the event; null only for the parameter catalogue. */
    @Column(name = "organization_id")
    private UUID organizationId;

    /** eventType carried by the envelope. */
    @Column(name = "event_type", nullable = false, length = NAME_LENGTH)
    private String eventType;

    /** Topic the event was read from. */
    @Column(name = "source_topic", nullable = false, length = KEY_LENGTH)
    private String sourceTopic;

    /** Key the version ordering applies to, null when the event carries none. */
    @Column(name = "aggregate_key", length = KEY_LENGTH)
    private String aggregateKey;

    /** Version carried by the event, null when the producer sends none. */
    @Column(name = "event_version")
    private Integer eventVersion;

    /** Instant the event was accepted by the consumer. */
    @Column(name = "processed_at", nullable = false)
    private OffsetDateTime processedAt;

    /**
     * Stamps the processing instant in UTC when the consumer did not set one.
     * The column default only covers plain SQL inserts, not the JPA ones.
     */
    @PrePersist
    void stampProcessedAt() {
        if (processedAt == null) {
            processedAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }
}
