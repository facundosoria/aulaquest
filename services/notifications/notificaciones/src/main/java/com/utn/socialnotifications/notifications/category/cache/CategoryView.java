package com.utn.socialnotifications.notifications.category.cache;

import java.time.Instant;
import java.util.List;

/**
 * Immutable copy of one category and the types mapped to it, as held by the catalog cache.
 *
 * @param code stable key, also the transloco key suffix.
 * @param defaultLabel fallback label.
 * @param sortOrder position in the filter list.
 * @param active whether the category is shown in the filter.
 * @param systemDefined whether the category is protected.
 * @param updatedBy admin that last changed the category.
 * @param updatedAt last update of the category row.
 * @param types notification types mapped to the category, ascending.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record CategoryView(String code,
                           String defaultLabel,
                           int sortOrder,
                           boolean active,
                           boolean systemDefined,
                           String updatedBy,
                           Instant updatedAt,
                           List<String> types) {

    /**
     * Defensive copy of the type list.
     *
     * @param code stable key.
     * @param defaultLabel fallback label.
     * @param sortOrder position in the filter list.
     * @param active whether the category is shown in the filter.
     * @param systemDefined whether the category is protected.
     * @param updatedBy admin that last changed the category.
     * @param updatedAt last update of the category row.
     * @param types notification types mapped to the category.
     */
    public CategoryView {
        types = types == null ? List.of() : List.copyOf(types);
    }
}
