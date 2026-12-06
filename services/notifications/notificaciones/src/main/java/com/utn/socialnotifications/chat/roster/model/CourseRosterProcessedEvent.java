package com.utn.socialnotifications.chat.roster.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Record of a course event already processed by the chat roster projector.
 */
@Entity
@Table(name = "chat_roster_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class CourseRosterProcessedEvent {

    /** Identifier of the consumed event. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** When the event was projected. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * Required by JPA.
     */
    protected CourseRosterProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates the record of a consumed roster event.
     *
     * @param consumedEventId identifier of the event.
     * @param consumedAt moment it was projected.
     */
    public CourseRosterProcessedEvent(final UUID consumedEventId, final Instant consumedAt) {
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
     * Gets the moment the event was projected.
     *
     * @return processing timestamp.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
