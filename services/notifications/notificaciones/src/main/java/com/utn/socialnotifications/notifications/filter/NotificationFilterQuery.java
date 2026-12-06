package com.utn.socialnotifications.notifications.filter;

import io.swagger.v3.oas.annotations.Parameter;
import java.util.List;

/**
 * Raw filter parameters of {@code GET /api/notifications}, bound from the query string.
 *
 * @param categories category codes; repeat the parameter or separate with commas.
 * @param category single category code to filter by (HU-18 alias of {@code categories}).
 * @param unreadOnly {@code true} keeps only unread notifications.
 * @param from first day to include, {@code yyyy-MM-dd}.
 * @param to last day to include, {@code yyyy-MM-dd}.
 * @param q search box text: words, numbers and dates.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationFilterQuery(
        @Parameter(description = "Category codes to keep; repeat the parameter or separate with commas.",
                example = "MENSAJES,SUBASTAS") List<String> categories,
        @Parameter(description = "Single PAL category code to keep; alias of categories.",
                example = "DESAFIOS") String category,
        @Parameter(description = "true keeps only unread notifications.") Boolean unreadOnly,
        @Parameter(description = "First day to include, yyyy-MM-dd, in the service time zone.",
                example = "2026-10-01") String from,
        @Parameter(description = "Last day to include, yyyy-MM-dd, in the service time zone.",
                example = "2026-10-15") String to,
        @Parameter(description = "Search box text: words (accent- and case-insensitive), numbers and dates "
                + "such as 15/10 or 2026-10-15.", example = "parcial 15/10") String q) {

    /**
     * Backward-compatible constructor without single {@code category} alias.
     *
     * @param initialCategories category codes list.
     * @param initialUnreadOnly unread flag.
     * @param initialFrom from day.
     * @param initialTo to day.
     * @param initialQ search query text.
     */
    public NotificationFilterQuery(
            final List<String> initialCategories,
            final Boolean initialUnreadOnly,
            final String initialFrom,
            final String initialTo,
            final String initialQ) {
        this(initialCategories, null, initialUnreadOnly, initialFrom, initialTo, initialQ);
    }

    /**
     * Resolves the effective category codes list merging {@code categories} and {@code category}.
     *
     * @return effective category strings to parse.
     */
    public List<String> effectiveCategories() {
        if (categories != null && !categories.isEmpty()) {
            return categories;
        }
        if (category != null && !category.isBlank()) {
            return List.of(category.trim());
        }
        return List.of();
    }
}
