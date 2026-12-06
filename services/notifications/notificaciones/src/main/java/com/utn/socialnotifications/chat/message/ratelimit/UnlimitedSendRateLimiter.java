package com.utn.socialnotifications.chat.message.ratelimit;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Placeholder limiter that never refuses. It stands in until a real limiter is configured; the real
 * one is picked when {@code app.chat.rate-limit.enabled} is true (the default).
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
@ConditionalOnProperty(name = "app.chat.rate-limit.enabled", havingValue = "false")
public final class UnlimitedSendRateLimiter implements SendRateLimiter {

    @Override
    public void acquire(final UUID authorId) {
        // Nothing to count.
    }
}
