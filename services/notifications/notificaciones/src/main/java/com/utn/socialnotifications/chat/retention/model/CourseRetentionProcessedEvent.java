package com.utn.socialnotifications.chat.retention.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Record of an archived course event already processed by the retention start service (HU 5/2 - T03).
 */
@Entity
@Table(name = "chat_course_retention_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class CourseRetentionProcessedEvent {

    /** Event identifier from Kafka envelope. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Course that was archived. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** When the retention start was processed. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * Required by JPA.
     */
    protected CourseRetentionProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates a processed event record.
     *
     * @param targetEventId event identifier.
     * @param targetCourseId course identifier.
     * @param timestamp timestamp when processed.
     */
    public CourseRetentionProcessedEvent(final UUID targetEventId,
                                         final UUID targetCourseId,
                                         final Instant timestamp) {
        this.eventId = targetEventId;
        this.courseId = targetCourseId;
        this.processedAt = timestamp;
    }

    /**
     * Gets event ID.
     *
     * @return event UUID.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets course ID.
     *
     * @return course UUID.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets processed timestamp.
     *
     * @return processed instant.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
