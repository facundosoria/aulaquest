package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

/**
 * A Kafka event is unique only within a logical consumer. The same platform
 * event may intentionally feed multiple course-service consumer groups.
 *
 * @param consumerName stable name of the logical consumer
 * @param eventId platform event identifier
 */
@Embeddable
public record ProcessedKafkaEventId(
        @Column(name = "consumer_name", nullable = false, length = ProcessedKafkaEvent.MAX_CONSUMER_NAME_LENGTH)
        String consumerName,
        @Column(name = "event_id", nullable = false) UUID eventId) implements Serializable {
}
