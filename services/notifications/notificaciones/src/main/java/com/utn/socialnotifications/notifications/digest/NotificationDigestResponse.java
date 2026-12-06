package com.utn.socialnotifications.notifications.digest;

import java.util.List;

/**
 * Response payload containing consolidated notification digests.
 *
 * @param items aggregated digest items.
 * @param totalUnaggregatedCount total individual notifications before aggregation.
 * @param totalDigestCount number of consolidated groups.
 */
public record NotificationDigestResponse(
        List<NotificationDigestItem> items,
        int totalUnaggregatedCount,
        int totalDigestCount
) {
}
