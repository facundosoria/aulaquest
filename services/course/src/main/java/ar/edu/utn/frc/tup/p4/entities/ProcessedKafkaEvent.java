package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Inbox record for an event whose Kafka consumer effect was committed.
 */
@Entity
@Table(name = "processed_kafka_events")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedKafkaEvent {

    /** Maximum allowed characters for a consumer name. */
    public static final int MAX_CONSUMER_NAME_LENGTH = 100;

    /** Maximum allowed characters for an event type. */
    public static final int MAX_EVENT_TYPE_LENGTH = 100;

    /** Consumer and platform event that committed the effect. */
    @EmbeddedId
    private ProcessedKafkaEventId id;

    /** Event type accepted by the consumer. */
    @Column(name = "event_type", nullable = false, length = MAX_EVENT_TYPE_LENGTH)
    private String eventType;

    /** Instant at which the event effect was committed. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
