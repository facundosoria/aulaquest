package com.utn.socialnotifications.notifications.filter;

import java.util.List;

/**
 * Body of {@code GET /api/notifications/categories}.
 *
 * @param categories categories the caller has notifications in, in filter order.
 */
public record CategorySummaryResponse(List<CategorySummary> categories) {
}
