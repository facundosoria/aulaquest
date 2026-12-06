package com.utn.socialnotifications.chat.service;

import java.util.UUID;

/**
 * Answers whether a user is currently watching a channel.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface PresencePort {

    /**
     * Returns true when any active session for the user is viewing the channel.
     *
     * <p>Implementations must fail open: if presence cannot be determined, return {@code false} so
     * a notification is over-sent instead of lost.</p>
     *
     * @param userId user identifier.
     * @param channelId channel identifier.
     * @return true when the user is already viewing the channel.
     */
    boolean isViewing(UUID userId, UUID channelId);
}
