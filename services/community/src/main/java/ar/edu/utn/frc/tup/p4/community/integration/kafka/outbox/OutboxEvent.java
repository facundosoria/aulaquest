package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Row of the {@code outbox_events} table as read by the relay.
 *
 * @param id id of the event, equal to the envelope {@code event_id}
 * @param topic destination topic
 * @param messageKey Kafka message key
 * @param eventType type of the event
 * @param payload serialized envelope JSON
 * @param organizationId owner organization, copied from the persisted cohort community
 * @param traceparent W3C trace context captured when the event was written
 * @param requestId gateway correlation id captured when the event was written
 * @param createdAt when the row was inserted
 * @param publishedAt when the row was published, null while pending
 */
@SuppressWarnings("PMD.CommentSize")
public record OutboxEvent(
        UUID id,
        String topic,
        String messageKey,
        String eventType,
        String payload,
        UUID organizationId,
        String traceparent,
        String requestId,
        OffsetDateTime createdAt,
        OffsetDateTime publishedAt) {
}
