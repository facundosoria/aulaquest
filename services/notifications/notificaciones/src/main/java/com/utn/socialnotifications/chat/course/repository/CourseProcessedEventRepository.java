package com.utn.socialnotifications.chat.course.repository;

import com.utn.socialnotifications.chat.course.model.CourseProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Events the projection has already consumed, keyed by event identifier.
 */
public interface CourseProcessedEventRepository extends JpaRepository<CourseProcessedEvent, UUID> {

    /**
     * Answers whether an event was already projected.
     *
     * @param eventId identifier of the event.
     * @return true when the event was processed before.
     */
    boolean existsByEventId(UUID eventId);
}
