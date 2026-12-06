package ar.edu.utn.frc.tup.p4.administration.dtos.events;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Domain event to be written into the Transactional Outbox by {@code
 * DomainEventOutbox}. The outbox wraps the payload in the six-field platform
 * envelope.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OutboxEventRequestDto {

    /** Aggregate type that produced the event, e.g. "StudentRisk". */
    private String aggregateType;

    /** Identifier of the aggregate that produced the event. */
    private String aggregateId;

    /**
     * Kafka Message Key: keeps the order of the events that share it, e.g.
     * a cohort identifier.
     */
    private String partitionKey;

    /** Event type in SCREAMING_SNAKE_CASE, e.g. "STUDENT_AT_HIGH_RISK". */
    private String eventType;

    /**
     * Typed payload of the event; it becomes the "payload" field of the
     * envelope.
     */
    private Object payload;

    /** Destination topic; null means the default administration topic. */
    private String topic;

    /** Organization associated with the event, null for platform-wide events. */
    private UUID organizationId;
}
