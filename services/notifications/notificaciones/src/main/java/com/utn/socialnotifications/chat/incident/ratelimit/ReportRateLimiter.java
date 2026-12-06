package com.utn.socialnotifications.chat.incident.ratelimit;

import java.util.UUID;

/**
 * Rate limiter for manual message reports to prevent mechanism abuse (HU 5/3 - T03).
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ReportRateLimiter {

    /**
     * Attempts to acquire permission to submit a message report.
     *
     * @param reporterId reporting user identifier.
     * @throws com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException when rate limit is exceeded.
     */
    void acquire(UUID reporterId);
}
