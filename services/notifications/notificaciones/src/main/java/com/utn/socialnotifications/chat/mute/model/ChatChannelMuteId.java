package com.utn.socialnotifications.chat.mute.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of a mute preference: one row per user and channel.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChatChannelMuteId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** User identifier. */
    private UUID userId;

    /** Channel identifier. */
    private UUID channelId;

    /**
     * Required by JPA.
     */
    public ChatChannelMuteId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param muteUserId user identifier.
     * @param muteChannelId channel identifier.
     */
    public ChatChannelMuteId(final UUID muteUserId, final UUID muteChannelId) {
        this.userId = muteUserId;
        this.channelId = muteChannelId;
    }

    /**
     * Gets the user identifier.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatChannelMuteId that)) {
            return false;
        }
        return Objects.equals(userId, that.userId) && Objects.equals(channelId, that.channelId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, channelId);
    }
}
