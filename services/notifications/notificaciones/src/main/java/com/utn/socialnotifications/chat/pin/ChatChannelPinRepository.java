package com.utn.socialnotifications.chat.pin;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Pins of course group channels.
 */
public interface ChatChannelPinRepository extends JpaRepository<ChatChannelPin, UUID> {

    /**
     * Pins of one channel, newest first.
     *
     * @param channelId channel.
     * @return pinned rows.
     */
    List<ChatChannelPin> findByChannelIdOrderByPinnedAtDesc(UUID channelId);

    /**
     * Finds one pin.
     *
     * @param channelId channel.
     * @param messageId message.
     * @return the pin, if present.
     */
    Optional<ChatChannelPin> findByChannelIdAndMessageId(UUID channelId, UUID messageId);

    /**
     * Counts the pins of one channel.
     *
     * @param channelId channel.
     * @return pin count.
     */
    long countByChannelId(UUID channelId);

    /**
     * Deletes one pin.
     *
     * @param channelId channel.
     * @param messageId message.
     */
    void deleteByChannelIdAndMessageId(UUID channelId, UUID messageId);
}
