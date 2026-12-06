package com.utn.socialnotifications.notifications.templates.dto;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import java.util.List;

/**
 * Detail of a notification template with its full version history (G02-T07).
 *
 * @param templateId unique template identifier.
 * @param eventType event type the template answers to.
 * @param versions every persisted version, oldest first.
 */
public record NotificationTemplateDetailResponse(
        String templateId,
        String eventType,
        List<NotificationTemplateResponse> versions) {

    /**
     * Builds a detail response from a non-empty list of versions of the same template.
     *
     * @param versions versions of one template, oldest first.
     * @return its representation for the admin API.
     */
    public static NotificationTemplateDetailResponse from(final List<NotificationTemplate> versions) {
        NotificationTemplate first = versions.get(0);
        List<NotificationTemplateResponse> mapped = versions.stream()
                .map(NotificationTemplateResponse::from)
                .toList();
        return new NotificationTemplateDetailResponse(first.getTemplateId(), first.getEventType(), mapped);
    }
}
