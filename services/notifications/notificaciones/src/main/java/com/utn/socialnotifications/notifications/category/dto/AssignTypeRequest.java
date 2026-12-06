package com.utn.socialnotifications.notifications.category.dto;

import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Body of {@code PUT /admin/notification-categories/types/{notificationType}}.
 *
 * @param categoryCode category the type moves to.
 * @param reason reason recorded in the audit.
 */
public record AssignTypeRequest(@NotBlank @Pattern(regexp = CategorySpecs.CODE_PATTERN) String categoryCode,
                                @NotBlank String reason) {
}
