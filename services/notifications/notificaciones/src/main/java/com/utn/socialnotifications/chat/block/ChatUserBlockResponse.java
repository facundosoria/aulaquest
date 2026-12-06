package com.utn.socialnotifications.chat.block;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One directed block as the API returns it.
 *
 * @param blockedUserId person who was blocked.
 * @param createdAt when the block was first created.
 * @param active whether the block is currently in force.
 */
public record ChatUserBlockResponse(
        @JsonProperty("blocked_user_id") UUID blockedUserId,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("active") boolean active) {

    /**
     * Maps a persisted block.
     *
     * @param block persisted row.
     * @return API row.
     */
    public static ChatUserBlockResponse from(final ChatUserBlock block) {
        return new ChatUserBlockResponse(block.getBlockedId(), block.getCreatedAt(), block.isActive());
    }
}
