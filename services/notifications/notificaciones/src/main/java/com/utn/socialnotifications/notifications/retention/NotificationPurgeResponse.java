package com.utn.socialnotifications.notifications.retention;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Result of a notification retention purge execution.
 *
 * @param purgedCount total number of expired notifications removed.
 * @param cutoffTimestamp moment before which notifications were purged.
 * @param executedAt execution timestamp.
 */
public record NotificationPurgeResponse(
        @JsonProperty("purged_count")
        @JsonAlias("purgedCount")
        int purgedCount,

        @JsonProperty("cutoff_timestamp")
        @JsonAlias("cutoffTimestamp")
        Instant cutoffTimestamp,

        @JsonProperty("executed_at")
        @JsonAlias("executedAt")
        Instant executedAt
) {
}
