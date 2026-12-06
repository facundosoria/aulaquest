package com.utn.socialnotifications.notifications.triggercatalog.dto;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

/**
 * Request body for updating a notification trigger.
 *
 * @param reason why the trigger is updated, recorded in the audit log.
 * @param templateId new referenced notification template, when reassigned.
 * @param status new operational status, when flipped.
 */
@SuppressWarnings("PMD.CommentSize")
public record UpdateTriggerRequest(@NotBlank String reason,
                                   String templateId,
                                   TriggerStatus status) {

    /**
     * An update must change at least one mutable field; the channel is not updatable.
     *
     * @return true when the request carries a template or status change.
     */
    @AssertTrue(message = "At least one of templateId or status must be provided")
    public boolean isChanged() {
        return templateId != null || status != null;
    }
}
