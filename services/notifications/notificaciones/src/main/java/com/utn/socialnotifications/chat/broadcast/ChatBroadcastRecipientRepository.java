package com.utn.socialnotifications.chat.broadcast;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Recipients of diffusion campaigns.
 */
public interface ChatBroadcastRecipientRepository extends JpaRepository<ChatBroadcastRecipient, UUID> {

    /**
     * Lists the recipients of one campaign.
     *
     * @param broadcastId campaign identifier.
     * @return recipient rows.
     */
    List<ChatBroadcastRecipient> findByBroadcastIdOrderByUserIdAsc(UUID broadcastId);

    /**
     * Lists the recipients of several campaigns in one read.
     *
     * @param broadcastIds campaign identifiers.
     * @return recipient rows.
     */
    List<ChatBroadcastRecipient> findByBroadcastIdIn(Collection<UUID> broadcastIds);

    /**
     * Lists the recipients of one campaign message.
     *
     * @param broadcastMessageId campaign message identifier.
     * @return recipient rows.
     */
    List<ChatBroadcastRecipient> findByBroadcastMessageIdOrderByUserIdAsc(UUID broadcastMessageId);

    /**
     * Counts the recipients of one campaign message.
     *
     * @param broadcastMessageId campaign message identifier.
     * @return number of recipient rows.
     */
    long countByBroadcastMessageId(UUID broadcastMessageId);
}
