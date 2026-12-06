package com.utn.socialnotifications.notifications.triggercatalog.dto;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerSpecs;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request body for creating a notification trigger.
 *
 * @param triggerId trigger business key, restricted to the catalog charset.
 * @param triggerName human-readable trigger name.
 * @param templateId referenced notification template.
 * @param reason why the trigger is created, recorded in the audit log.
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateTriggerRequest(@NotBlank
                                   @Pattern(regexp = TriggerSpecs.TRIGGER_ID_PATTERN)
                                   String triggerId,
                                   @NotBlank String triggerName,
                                   @NotBlank String templateId,
                                   @NotBlank String reason) {
}
