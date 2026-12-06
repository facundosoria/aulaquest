package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Result of a moderation action: the content it hit and whether it is hidden
 * after the action, plus the report it closed when one was informed.
 *
 * @param targetType kind of moderated content
 * @param targetId identifier of the moderated content
 * @param action action that was applied, HIDE or RESTORE
 * @param hidden whether the content is hidden after the action
 * @param reportId report closed by this action, or null when not informed
 * @param reportStatus status of that report after the action, or null
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ModerationActionResponse(
        @JsonProperty("target_type")
        String targetType,

        @JsonProperty("target_id")
        UUID targetId,

        @JsonProperty("action")
        String action,

        @JsonProperty("hidden")
        boolean hidden,

        @JsonProperty("report_id")
        UUID reportId,

        @JsonProperty("report_status")
        String reportStatus
) {
}
