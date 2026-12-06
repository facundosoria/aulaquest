package com.utn.socialnotifications.chat.message.ratelimit;

import java.util.UUID;

/**
 * Limits how fast one author can send. It is the first stage of the send path, before any database
 * access, and it applies to every way in (HTTP and STOMP), across all channels.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SendRateLimiter {

    /**
     * Counts one send attempt of the author and refuses it when the author is over the limit.
     * Implementations must fail open: when what keeps the count is unavailable the send goes through.
     *
     * @param authorId who is sending.
     * @throws RateLimitedException when the author is over the limit.
     */
    void acquire(UUID authorId);
}
