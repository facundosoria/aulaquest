package com.utn.socialnotifications.chat.course.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Raised after the local course projection changed for a course.
 *
 * <p>The projection is fed by Kafka, but the chat module does not listen to Kafka twice: whoever
 * needs to react to an activation or a roster change subscribes to this internal Spring event and
 * reads the projection. It is published inside the writing transaction, so a listener that cares
 * about committed data should annotate itself with
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}.</p>
 *
 * @param courseId course (cohort) identifier whose projection moved.
 * @param occurredAt moment of the change.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseProjectionChangedEvent(UUID courseId, Instant occurredAt) {
}
