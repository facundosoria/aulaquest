package com.utn.socialnotifications.chat.broadcast;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Messages sent inside diffusion campaigns.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatBroadcastMessageRepository extends JpaRepository<ChatBroadcastMessage, UUID> {

    /**
     * Lists the messages of one campaign, newest first.
     *
     * @param broadcastId campaign identifier.
     * @param pageable page request.
     * @return one page of messages.
     */
    Page<ChatBroadcastMessage> findByBroadcastIdOrderBySentAtDescIdDesc(UUID broadcastId,
                                                                  Pageable pageable);

    /**
     * Lists every message of several campaigns in one read.
     *
     * @param broadcastIds campaign identifiers.
     * @return messages, newest first within each campaign.
     */
    List<ChatBroadcastMessage> findByBroadcastIdInOrderBySentAtDescIdDesc(Collection<UUID> broadcastIds);

    /**
     * Reads the first message of a campaign. Its recipients hold the campaign audience.
     *
     * @param broadcastId campaign identifier.
     * @return the first message, when it exists.
     */
    Optional<ChatBroadcastMessage> findFirstByBroadcastIdOrderBySentAtAscIdAsc(UUID broadcastId);

    /**
     * Counts the messages of one campaign.
     *
     * @param broadcastId campaign identifier.
     * @return number of messages.
     */
    long countByBroadcastId(UUID broadcastId);

    /**
     * Finds the message appended under an idempotency key.
     *
     * @param broadcastId campaign identifier.
     * @param requestId idempotency key.
     * @return the message, if it exists.
     */
    Optional<ChatBroadcastMessage> findByBroadcastIdAndRequestId(UUID broadcastId, String requestId);
}

