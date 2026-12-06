package com.utn.socialnotifications.chat.poll;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Polls.
 */
public interface ChatPollRepository extends JpaRepository<ChatPoll, UUID> {

    /**
     * Finds the poll attached to a message.
     *
     * @param messageId message.
     * @return the poll, if present.
     */
    Optional<ChatPoll> findByMessageId(UUID messageId);

    /**
     * Finds the polls of a set of messages.
     *
     * @param messageIds messages.
     * @return polls.
     */
    List<ChatPoll> findByMessageIdIn(Collection<UUID> messageIds);
}
