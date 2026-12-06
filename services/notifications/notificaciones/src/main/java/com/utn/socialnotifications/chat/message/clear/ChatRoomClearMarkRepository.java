package com.utn.socialnotifications.chat.message.clear;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for personal conversation clear marks (HU-10 T01).
 */
@Repository
public interface ChatRoomClearMarkRepository extends JpaRepository<ChatRoomClearMark, UUID> {

    /**
     * Finds the clear mark for a user–channel pair, if any.
     *
     * @param userId user identifier.
     * @param channelId channel identifier.
     * @return the mark, if the user has cleared this channel.
     */
    Optional<ChatRoomClearMark> findByUserIdAndChannelId(UUID userId, UUID channelId);
}
