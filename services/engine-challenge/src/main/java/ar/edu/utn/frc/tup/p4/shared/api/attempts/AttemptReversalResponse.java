package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** State of a reversal request after it was recorded.
 * @param attemptId reversed attempt
 * @param status PENDING until Accounting answers the reversal event
 * @param reason why the attempt is reversed, as written by the requester
 * @param requestedBy professor or administrator that requested the reversal
 * @param requestedByRole role of the requester, as published on the bus
 * @param requestedAt moment the reversal was requested
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptReversalResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        AttemptReversalStatus status,
        String reason,
        @JsonProperty("requested_by")
        UUID requestedBy,
        @JsonProperty("requested_by_role")
        String requestedByRole,
        @JsonProperty("requested_at")
        Instant requestedAt) {
}
