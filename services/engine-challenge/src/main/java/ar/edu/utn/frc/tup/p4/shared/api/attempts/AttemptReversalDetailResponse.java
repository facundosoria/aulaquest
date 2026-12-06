package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Reversal attached to an attempt history item.
 * @param eventId CHALLENGE_REVERSED event asking Accounting to reverse
 * @param closureEventId original CHALLENGE_COMPLETED event being reversed
 * @param reason why the attempt is reversed, as written by the requester
 * @param requestedBy professor or administrator that requested the reversal
 * @param requestedByRole role of the requester, as published on the bus
 * @param requestedAt moment the reversal was requested
 * @param status PENDING, APPLIED or REJECTED
 * @param rejectionReason Accounting rejection code, null until resolved
 * @param responseEventId Accounting outcome event, null until one arrives
 * @param resolvedAt moment the Accounting outcome was recorded, else null
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public record AttemptReversalDetailResponse(
        @Schema(description = "Identifier of the CHALLENGE_REVERSED outbox event", format = "uuid")
        @JsonProperty("event_id")
        UUID eventId,

        @Schema(description = "Identifier of the original CHALLENGE_COMPLETED closure event", format = "uuid")
        @JsonProperty("closure_event_id")
        UUID closureEventId,

        @Schema(description = "Justification written by staff requesting the reversal",
                example = "Grading discrepancy in automated tests")
        String reason,

        @Schema(description = "Identifier of the professor or administrator who requested the reversal",
                format = "uuid")
        @JsonProperty("requested_by")
        UUID requestedBy,

        @Schema(description = "Role of the requester as published to Kafka", example = "PROFESSOR")
        @JsonProperty("requested_by_role")
        String requestedByRole,

        @Schema(description = "Timestamp when the reversal was requested")
        @JsonProperty("requested_at")
        Instant requestedAt,

        @Schema(description = "Lifecycle status of the reversal")
        AttemptReversalStatus status,

        @Schema(description = "Failure or rejection reason received from Accounting; null until resolved")
        @JsonProperty("rejection_reason")
        String rejectionReason,

        @Schema(description = "Identifier of the Accounting response event; null until resolved", format = "uuid")
        @JsonProperty("response_event_id")
        UUID responseEventId,

        @Schema(description = "Timestamp when Accounting resolved the reversal request; null until resolved")
        @JsonProperty("resolved_at")
        Instant resolvedAt) {

    /**
     * Builds a detail response from a persisted reversal entity.
     *
     * @param entity reversal entity, or null
     * @return detail response, or null when entity is null
     */
    public static AttemptReversalDetailResponse from(AttemptReversalEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AttemptReversalDetailResponse(
                entity.getEventId(),
                entity.getClosureEventId(),
                entity.getReason(),
                entity.getRequestedBy(),
                entity.getRequestedByRole(),
                entity.getRequestedAt(),
                entity.getStatus(),
                entity.getRejectionReason(),
                entity.getResponseEventId(),
                entity.getResolvedAt());
    }
}
