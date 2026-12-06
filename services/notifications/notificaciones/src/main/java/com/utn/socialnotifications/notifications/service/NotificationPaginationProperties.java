package com.utn.socialnotifications.notifications.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Page size bounds for the notification bell listing.
 *
 * @param defaultPageSize size used when the caller omits the parameter or sends a value below one.
 *                        Bound from {@code app.notifications.pagination.default-page-size}.
 * @param maxPageSize largest page size accepted. Larger requests are clamped to this value.
 *                    Bound from {@code app.notifications.pagination.max-page-size}.
 */
@ConfigurationProperties(prefix = "app.notifications.pagination")
@SuppressWarnings("PMD.CommentSize")
public record NotificationPaginationProperties(
        @DefaultValue("20") int defaultPageSize,
        @DefaultValue("50") int maxPageSize) {
}
