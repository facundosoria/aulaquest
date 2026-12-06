package com.utn.socialnotifications.notifications.templates.logging;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Structured log payload emitted when a payload discrepancy is detected (G02-T11).
 *
 * @param eventType event type identifier.
 * @param templateId unique template identifier.
 * @param version template version number.
 * @param discrepancyType category of discrepancy.
 * @param variableName name of the affected variable.
 * @param timestamp instant when the discrepancy was detected.
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateDiscrepancyLog(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("template_id") String templateId,
        @JsonProperty("version") int version,
        @JsonProperty("discrepancy_type") TemplateDiscrepancyType discrepancyType,
        @JsonProperty("variable_name") String variableName,
        @JsonProperty("timestamp") Instant timestamp) {
}
