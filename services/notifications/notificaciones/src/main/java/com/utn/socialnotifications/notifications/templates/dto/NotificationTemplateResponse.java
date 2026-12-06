package com.utn.socialnotifications.notifications.templates.dto;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Representation of one notification template version returned by the admin API (G02-T07).
 *
 * @param templateId unique template identifier.
 * @param eventType event type the template answers to.
 * @param titleTemplate title text with placeholders.
 * @param bodyTemplate body text with placeholders.
 * @param requiredVariables variables the payload must supply.
 * @param fallbackValues variable names to fallback values.
 * @param variableTypes variable names to expected types.
 * @param version version number.
 * @param status lifecycle status.
 * @param updatedByAdminId admin who last edited this version.
 * @param updatedAt timestamp of the last edition.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationTemplateResponse(
        String templateId,
        String eventType,
        String titleTemplate,
        String bodyTemplate,
        List<String> requiredVariables,
        Map<String, String> fallbackValues,
        Map<String, VariableType> variableTypes,
        int version,
        TemplateStatus status,
        String updatedByAdminId,
        Instant updatedAt) {

    /**
     * Builds a response from a domain template.
     *
     * @param template domain template.
     * @return its representation for the admin API.
     */
    public static NotificationTemplateResponse from(final NotificationTemplate template) {
        return new NotificationTemplateResponse(
                template.getTemplateId(),
                template.getEventType(),
                template.getTitleTemplate(),
                template.getBodyTemplate(),
                template.getRequiredVariables(),
                template.getFallbackValues(),
                template.getVariableTypes(),
                template.getVersion(),
                template.getStatus(),
                template.getUpdatedByAdminId(),
                template.getUpdatedAt());
    }
}
