package com.utn.socialnotifications.chat.dto;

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
     * Retains the historical constructor for callers without an organization value.
     *
     * @param id event identifier.
     * @param type event type.
     * @param version event payload contract version.
     * @param eventTime event time.
     * @param publishedBy service that published the event.
     * @param body event-specific body.
     */
    public EventEnvelope(final UUID id, final String type, final Integer version,
                         final Instant eventTime, final String publishedBy, final T body) {
        this(id, type, version, eventTime, publishedBy, null, body);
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
        return create(eventType, producer, null, payload);
    }

    /**
     * Creates an organization-scoped envelope with a generated id and current UTC timestamp.
     *
     * @param eventType event type.
     * @param producer service that publishes the event.
     * @param organizationId event organization.
     * @param payload event-specific body.
     * @return event envelope.
     */
    public static <T> EventEnvelope<T> create(final String eventType, final String producer,
                                               final UUID organizationId, final T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.now(), producer, organizationId, payload);
    }
}
