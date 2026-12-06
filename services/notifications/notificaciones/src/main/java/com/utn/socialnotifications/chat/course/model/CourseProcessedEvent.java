package com.utn.socialnotifications.chat.course.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Record of a courses.lifecycle event already projected.
 *
 * <p>Kafka can redeliver a batch after a rebalance, and the projection must not change twice for
 * the same event. The presence of the event identifier is what makes consumption idempotent, which
 * is stronger than relying only on the timestamp ordering.</p>
 */
@Entity
@Table(name = "chat_course_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class CourseProcessedEvent {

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
    protected CourseProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates the record of a consumed event.
     *
     * @param consumedEventId identifier of the event.
     * @param consumedAt moment it was projected.
     */
    public CourseProcessedEvent(final UUID consumedEventId, final Instant consumedAt) {
        this.eventId = consumedEventId;
        this.processedAt = consumedAt;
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
     * @return processed timestamp.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
