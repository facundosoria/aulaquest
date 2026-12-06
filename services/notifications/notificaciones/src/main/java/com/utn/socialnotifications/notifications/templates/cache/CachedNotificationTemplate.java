package com.utn.socialnotifications.notifications.templates.cache;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Serializable snapshot of a notification template stored in Redis (G02-T10). The domain model is
 * immutable and free of persistence annotations, so caching uses this record as its wire shape.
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
 * @param updatedByAdminId admin who last edited the version.
 * @param updatedAt timestamp of the last edition.
 */
@SuppressWarnings("PMD.CommentSize")
public record CachedNotificationTemplate(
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
     * Builds the cache snapshot from a domain template.
     *
     * @param template domain template.
     * @return the cache snapshot.
     */
    public static CachedNotificationTemplate from(final NotificationTemplate template) {
        return new CachedNotificationTemplate(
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

    /**
     * Rebuilds the domain template, re-validating it through its builder.
     *
     * @return the domain template.
     */
    public NotificationTemplate toDomain() {
        return NotificationTemplate.builder()
                .templateId(templateId)
                .eventType(eventType)
                .titleTemplate(titleTemplate)
                .bodyTemplate(bodyTemplate)
                .requiredVariables(requiredVariables)
                .fallbackValues(fallbackValues)
                .variableTypes(variableTypes)
                .version(version)
                .status(status)
                .updatedByAdminId(updatedByAdminId)
                .updatedAt(updatedAt)
                .build();
    }
}
