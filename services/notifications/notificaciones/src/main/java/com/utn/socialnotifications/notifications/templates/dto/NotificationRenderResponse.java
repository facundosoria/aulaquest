package com.utn.socialnotifications.notifications.templates.dto;

import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;

/**
 * Response payload containing rendered notification details (G02-T08).
 *
 * @param templateFound whether an approved template was resolved.
 * @param eventType the requested event type.
 * @param templateId identifier of the applied template (null when not found).
 * @param version version of the applied template (0 when not found).
 * @param title rendered title text (null when not found).
 * @param body rendered body text (null when not found).
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationRenderResponse(
        boolean templateFound,
        String eventType,
        String templateId,
        int version,
        String title,
        String body) {

    /**
     * Builds response from engine result.
     *
     * @param rendered result from the engine.
     * @return response dto.
     */
    public static NotificationRenderResponse from(final RenderedNotification rendered) {
        return new NotificationRenderResponse(
                rendered.templateFound(),
                rendered.eventType(),
                rendered.templateId(),
                rendered.version(),
                rendered.title(),
                rendered.body());
    }
}
