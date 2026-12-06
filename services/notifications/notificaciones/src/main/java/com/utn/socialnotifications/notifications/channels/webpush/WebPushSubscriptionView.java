package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Public representation of an active WebPush browser subscription.
 *
 * @param id subscription identifier.
 * @param userId owner user identifier.
 * @param endpoint push service URL.
 * @param userAgent device or browser user agent.
 * @param createdAt registration moment.
 * @param active true if currently active.
 */
public record WebPushSubscriptionView(
        @JsonProperty("id")
        @JsonAlias("id")
        UUID id,

        @JsonProperty("user_id")
        @JsonAlias("userId")
        UUID userId,

        @JsonProperty("endpoint")
        @JsonAlias("endpoint")
        String endpoint,

        @JsonProperty("user_agent")
        @JsonAlias("userAgent")
        String userAgent,

        @JsonProperty("created_at")
        @JsonAlias("createdAt")
        Instant createdAt,

        @JsonProperty("active")
        @JsonAlias("active")
        boolean active
) {
}
