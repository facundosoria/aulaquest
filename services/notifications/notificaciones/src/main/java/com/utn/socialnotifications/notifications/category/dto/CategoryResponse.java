package com.utn.socialnotifications.notifications.category.dto;

import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import java.time.Instant;
import java.util.List;

/**
 * Admin view of a category and its mapped types.
 *
 * @param code stable key; the frontend translates {@code notifications.categories.CODE}.
 * @param defaultLabel fallback label.
 * @param sortOrder position in the filter list.
 * @param active whether the category is shown in the filter.
 * @param systemDefined whether the category is protected.
 * @param types notification types mapped to it.
 * @param updatedBy admin that last changed the category.
 * @param updatedAt last change of the category.
 */
@SuppressWarnings("PMD.CommentSize")
public record CategoryResponse(String code,
                               String defaultLabel,
                               int sortOrder,
                               boolean active,
                               boolean systemDefined,
                               List<String> types,
                               String updatedBy,
                               Instant updatedAt) {

    /**
     * Builds the response from a cached view.
     *
     * @param view cached category.
     * @return response.
     */
    public static CategoryResponse from(final CategoryView view) {
        return new CategoryResponse(view.code(), view.defaultLabel(), view.sortOrder(), view.active(),
                view.systemDefined(), view.types(), view.updatedBy(), view.updatedAt());
    }
}
