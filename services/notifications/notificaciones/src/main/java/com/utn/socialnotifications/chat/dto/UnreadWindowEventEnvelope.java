package com.utn.socialnotifications.chat.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * EventoDTO variant agreed for CHAT_UNREAD_MESSAGES: no eventVersion field.
 *
 * @param <T> payload type.
 * @param eventId event identifier used for idempotency.
 * @param eventType event type in SCREAMING_SNAKE.
 * @param timestamp server timestamp in UTC.
 * @param producer service that published the event.
 * @param payload event-specific body.
 */
@SuppressWarnings("PMD.CommentSize")
public record UnreadWindowEventEnvelope<T>(UUID eventId,
                                           String eventType,
                                           Instant timestamp,
                                           String producer,
                                           T payload) {

    /**
     * Creates an envelope with a generated event id.
     *
     * @param eventTypeValue event type.
     * @param producerValue producer name.
     * @param payloadValue event payload.
     * @param <T> payload type.
     * @return event envelope.
     */
    public static <T> UnreadWindowEventEnvelope<T> create(final String eventTypeValue,
                                                          final String producerValue,
                                                          final T payloadValue) {
        return new UnreadWindowEventEnvelope<>(UUID.randomUUID(), eventTypeValue, Instant.now(), producerValue,
                payloadValue);
    }
}
