package com.utn.socialnotifications.chat.moderation.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Record of an LLM moderation event already processed by the chat moderation consumer.
 */
@Entity
@Table(name = "chat_moderation_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class ChatModerationProcessedEvent {

    /** Identifier of the consumed event. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** When the event was processed. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * Required by JPA.
     */
    protected ChatModerationProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates the record of a consumed moderation event.
     *
     * @param consumedEventId identifier of the event.
     * @param consumedAt moment it was processed.
     */
    public ChatModerationProcessedEvent(final UUID consumedEventId, final Instant consumedAt) {
        this.eventId = Objects.requireNonNull(consumedEventId, "consumedEventId must not be null");
        this.processedAt = Objects.requireNonNull(consumedAt, "consumedAt must not be null");
    }

    /**
     * Gets the event identifier.
     *
     * @return event identifier.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets the moment the event was processed.
     *
     * @return processing timestamp.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
