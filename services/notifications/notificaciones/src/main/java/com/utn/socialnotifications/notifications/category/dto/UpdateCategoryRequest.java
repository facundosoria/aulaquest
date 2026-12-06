package com.utn.socialnotifications.notifications.category.dto;

import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /admin/notification-categories/{code}}. Omitted fields keep their value.
 *
 * @param defaultLabel new fallback label.
 * @param sortOrder new position in the filter list.
 * @param active new active flag; inactive categories are hidden and their types fall into {@code OTHER}.
 * @param reason reason recorded in the audit.
 */
@SuppressWarnings("PMD.CommentSize")
public record UpdateCategoryRequest(@Size(min = 1, max = CategorySpecs.LABEL_LENGTH) String defaultLabel,
                                    Integer sortOrder,
                                    Boolean active,
                                    @NotBlank String reason) {

    /**
     * Requires at least one field to change.
     *
     * @return {@code true} when a field is present.
     */
    @AssertTrue(message = "At least one of default_label, sort_order or active must be provided")
    public boolean isChanged() {
        return defaultLabel != null || sortOrder != null || active != null;
    }
}
