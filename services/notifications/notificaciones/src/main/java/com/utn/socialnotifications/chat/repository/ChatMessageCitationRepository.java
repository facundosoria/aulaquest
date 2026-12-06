package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatMessageCitation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Citations associated with chat messages. */
public interface ChatMessageCitationRepository extends JpaRepository<ChatMessageCitation, Object> {

    /**
     * Reads the citations of several messages in one query.
     *
     * @param messageIds generated message identifiers.
     * @return citations ordered by message and position.
     */
    List<ChatMessageCitation> findByMessageIdInOrderByMessageIdAscPositionAsc(List<UUID> messageIds);

    /**
     * Reads the citations of one message.
     *
     * @param messageId generated message identifier.
     * @return citations ordered by position.
     */
    List<ChatMessageCitation> findByMessageIdOrderByPositionAsc(UUID messageId);
}
