package com.utn.socialnotifications.shared.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.UUID;

/**
 * Public event contract used on the event bus.
 *
 * @param <T> payload type.
 * @param eventId event identifier used for idempotency.
 * @param eventType event type in English SCREAMING_SNAKE.
 * @param eventVersion event payload contract version.
 * @param timestamp event time in UTC.
 * @param producer service that published the event.
 * @param organizationId organization that owns the event; a consumer rejects an event without it.
 * @param payload event-specific body.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        Instant timestamp,
        String producer,
        UUID organizationId,
        T payload
) {

    /**
     * Retains the historical constructor for events and callers without an organization field.
     *
     * @param legacyEventId event identifier.
     * @param legacyEventType event type.
     * @param legacyEventVersion event payload contract version.
     * @param legacyTimestamp event time in UTC.
     * @param legacyProducer service that published the event.
     * @param legacyPayload event-specific body.
     */
    public EventEnvelope(final UUID legacyEventId, final String legacyEventType, final Integer legacyEventVersion,
                         final Instant legacyTimestamp, final String legacyProducer, final T legacyPayload) {
        this(legacyEventId, legacyEventType, legacyEventVersion, legacyTimestamp, legacyProducer, null, legacyPayload);
    }

    /**
     * Creates an envelope with a generated id and the current UTC timestamp.
     *
     * @param eventType event type.
     * @param producer service that publishes the event.
     * @param payload event-specific body.
     * @return event envelope.
     */
    public static <T> EventEnvelope<T> create(final String eventType, final String producer, final T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.now(), producer, payload);
    }

    /**
     * Creates an organization-scoped envelope with a generated id and the current UTC timestamp.
     *
     * @param eventType event type.
     * @param producer service that publishes the event.
     * @param organizationId event organization.
     * @param payload event-specific body.
     * @return event envelope.
     */
    public static <T> EventEnvelope<T> create(final String eventType, final String producer,
                                               final UUID organizationId, final T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.now(), producer,
                organizationId, payload);
    }
}
