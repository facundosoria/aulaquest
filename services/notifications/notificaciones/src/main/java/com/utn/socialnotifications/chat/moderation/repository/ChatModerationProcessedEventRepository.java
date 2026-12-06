package com.utn.socialnotifications.chat.moderation.repository;

import com.utn.socialnotifications.chat.moderation.model.ChatModerationProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Events the chat moderation consumer has already processed, keyed by event identifier.
 */
@Repository
public interface ChatModerationProcessedEventRepository
        extends JpaRepository<ChatModerationProcessedEvent, UUID> {

    /**
     * Answers whether an event was already processed.
     *
     * @param eventId identifier of the event.
     * @return true when the event was processed before.
     */
    boolean existsByEventId(UUID eventId);
}
