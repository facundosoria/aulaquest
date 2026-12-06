package com.utn.socialnotifications.notifications.templates.dto;

import com.utn.socialnotifications.notifications.templates.model.VariableType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

/**
 * Payload to create a notification template (G02-T07). The client supplies the
 * {@code templateId} (BR-01); the service starts the template as a draft.
 *
 * @param templateId unique, alphanumeric template identifier.
 * @param eventType event type the template answers to (BR-02).
 * @param titleTemplate title text with placeholders, max 120 characters (BR-03).
 * @param bodyTemplate body text with placeholders, max 500 characters (BR-03).
 * @param requiredVariables variables the payload must supply; null means none.
 * @param fallbackValues variable names to fallback values; null means none.
 * @param variableTypes variable names to expected types; null means all STRING.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationTemplateCreateRequest(
        @NotBlank @Size(max = TemplateFieldLimits.IDENTIFIER_MAX)
        @Pattern(regexp = "[A-Za-z0-9_]+") String templateId,
        @NotBlank @Size(max = TemplateFieldLimits.IDENTIFIER_MAX) String eventType,
        @NotBlank @Size(max = TemplateFieldLimits.TITLE_MAX) String titleTemplate,
        @NotBlank @Size(max = TemplateFieldLimits.BODY_MAX) String bodyTemplate,
        List<String> requiredVariables,
        Map<String, String> fallbackValues,
        Map<String, VariableType> variableTypes) {
}
