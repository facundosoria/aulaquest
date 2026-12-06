package com.utn.socialnotifications.notifications.category.dto;

import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/notification-categories}.
 *
 * @param code stable SCREAMING_SNAKE_CASE key; also the transloco key suffix.
 * @param defaultLabel fallback label shown when the frontend has no translation.
 * @param sortOrder position in the filter list.
 * @param reason reason recorded in the audit.
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateCategoryRequest(@NotBlank @Pattern(regexp = CategorySpecs.CODE_PATTERN) String code,
                                    @NotBlank @Size(max = CategorySpecs.LABEL_LENGTH) String defaultLabel,
                                    @NotNull Integer sortOrder,
                                    @NotBlank String reason) {
}
