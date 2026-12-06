package com.utn.socialnotifications.notifications.templates.dto;

import com.utn.socialnotifications.notifications.templates.model.VariableType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

/**
 * Payload to edit an existing notification template (G02-T07). The identifier
 * comes from the path; editing an approved template creates a new draft version
 * (BR-06). The event type must match the stored one.
 *
 * @param eventType event type of the template, validated against the stored value.
 * @param titleTemplate title text with placeholders, max 120 characters (BR-03).
 * @param bodyTemplate body text with placeholders, max 500 characters (BR-03).
 * @param requiredVariables variables the payload must supply; null means none.
 * @param fallbackValues variable names to fallback values; null means none.
 * @param variableTypes variable names to expected types; null means all STRING.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationTemplateUpdateRequest(
        @NotBlank @Size(max = TemplateFieldLimits.IDENTIFIER_MAX) String eventType,
        @NotBlank @Size(max = TemplateFieldLimits.TITLE_MAX) String titleTemplate,
        @NotBlank @Size(max = TemplateFieldLimits.BODY_MAX) String bodyTemplate,
        List<String> requiredVariables,
        Map<String, String> fallbackValues,
        Map<String, VariableType> variableTypes) {
}
