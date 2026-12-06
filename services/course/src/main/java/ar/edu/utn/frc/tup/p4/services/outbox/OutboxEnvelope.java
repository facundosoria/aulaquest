package ar.edu.utn.frc.tup.p4.services.outbox;

import java.util.Map;
import java.util.UUID;

/**
 * Immutable Kafka record captured by the outbox.
 * @param eventId contract identifier of the event
 * @param topic destination Kafka topic
 * @param messageKey Kafka partitioning key
 * @param payload serialized event envelope
 * @param headers Kafka headers by name
 */
public record OutboxEnvelope(UUID eventId, String topic, String messageKey, String payload,
                             Map<String, byte[]> headers) {
}
