package com.utn.socialnotifications.notifications.filter;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Validated bell filter. Every criterion is optional and they combine with AND.
 *
 * @param categories category codes to keep; empty keeps every category.
 * @param unreadOnly {@code true} keeps only unread notifications.
 * @param createdFrom inclusive lower bound of {@code created_at}, or {@code null}.
 * @param createdBefore exclusive upper bound of {@code created_at}, or {@code null}.
 * @param searchTerms search box terms; every term must match.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationFilter(Set<String> categories,
                                 boolean unreadOnly,
                                 Instant createdFrom,
                                 Instant createdBefore,
                                 List<SearchTerm> searchTerms) {

    /** Filter that keeps everything. */
    private static final NotificationFilter NONE = new NotificationFilter(Set.of(), false, null, null, List.of());

    /**
     * Defensive copy of the category set.
     *
     * @param categories category codes to keep.
     * @param unreadOnly unread flag.
     * @param createdFrom inclusive lower bound.
     * @param createdBefore exclusive upper bound.
     * @param searchTerms search box terms.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public NotificationFilter {
        categories = categories == null ? Set.of() : Set.copyOf(categories);
        searchTerms = searchTerms == null ? List.of() : List.copyOf(searchTerms);
    }

    /**
     * Returns the filter that keeps everything.
     *
     * @return empty filter.
     */
    public static NotificationFilter none() {
        return NONE;
    }

    /**
     * Tells whether the filter keeps everything.
     *
     * @return {@code true} when no criterion is set.
     */
    public boolean isEmpty() {
        return categories.isEmpty() && !unreadOnly && createdFrom == null && createdBefore == null
                && searchTerms.isEmpty();
    }
}
