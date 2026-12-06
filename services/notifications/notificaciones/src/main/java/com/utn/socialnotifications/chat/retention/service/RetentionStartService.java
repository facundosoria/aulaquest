package com.utn.socialnotifications.chat.retention.service;

import java.time.Instant;
import java.util.UUID;

/**
 * Service orchestrating the start of the retention cycle when a course is archived (HU 5/2 - T03).
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionStartService {

    /**
     * Starts retention for all academic channels associated with an archived course.
     *
     * <p>Processing is idempotent by {@code eventId}. Social channels and AI messages are left
     * untouched (BR-01). An archived course without docente channels terminates cleanly (BR-03).</p>
     *
     * @param eventId unique event identifier for idempotency.
     * @param courseId course identifier.
     * @param archivedAt timestamp when the course was archived.
     */
    void startRetentionForCourse(UUID eventId, UUID courseId, Instant archivedAt);
}
