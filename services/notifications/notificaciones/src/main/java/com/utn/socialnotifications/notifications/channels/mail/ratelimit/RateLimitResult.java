package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;

public record RateLimitResult(boolean allowed, FailureReason reason) {

    public static RateLimitResult accepted() {
        return new RateLimitResult(true, null);
    }

    public static RateLimitResult rejected(final FailureReason reason) {
        return new RateLimitResult(false, reason);
    }
}
