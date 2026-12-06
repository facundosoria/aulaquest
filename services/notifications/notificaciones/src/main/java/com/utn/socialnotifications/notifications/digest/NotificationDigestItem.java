package com.utn.socialnotifications.notifications.digest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An aggregated notification digest item grouping notifications within a time window.
 *
 * @param digestKey unique key identifying this aggregation group.
 * @param eventType event type of the aggregated notifications.
 * @param title consolidated or primary headline.
 * @param summary digest summary description.
 * @param count total notifications merged into this digest.
 * @param read whether all notifications in this group were read.
 * @param latestCreatedAt creation timestamp of the newest notification in the group.
 * @param notificationIds list of original notification identifiers.
 */
public record NotificationDigestItem(
        String digestKey,
        String eventType,
        String title,
        String summary,
        int count,
        boolean read,
        Instant latestCreatedAt,
        List<UUID> notificationIds
) {
}
