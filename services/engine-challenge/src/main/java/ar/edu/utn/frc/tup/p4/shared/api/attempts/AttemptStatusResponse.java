package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Professor-facing view of an attempt with its correction state.
 *
 * @param attemptId attempt identifier
 * @param status current attempt status
 * @param closureReason optional closing reason without a verdict
 * @param startedAt attempt start time
 * @param submittedAt submission time, when available
 * @param completedAt completion time, when available
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptStatusResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        AttemptStatus status,
        @JsonProperty("closure_reason")
        ClosureReason closureReason,
        @JsonProperty("started_at")
        LocalDateTime startedAt,
        @JsonProperty("submitted_at")
        LocalDateTime submittedAt,
        @JsonProperty("completed_at")
        LocalDateTime completedAt) {
}
