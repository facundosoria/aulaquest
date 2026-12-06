package com.utn.socialnotifications.chat.roster.repository;

import com.utn.socialnotifications.chat.roster.model.CourseRosterProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Events the chat roster projector has already consumed, keyed by event identifier.
 */
@Repository
public interface CourseRosterProcessedEventRepository extends JpaRepository<CourseRosterProcessedEvent, UUID> {

    /**
     * Answers whether an event was already processed.
     *
     * @param eventId identifier of the event.
     * @return true when the event was processed before.
     */
    boolean existsByEventId(UUID eventId);
}
