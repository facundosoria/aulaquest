package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.UUID;

/** State of an attempt after being annulled.
 * @param attemptId annulled attempt
 * @param status lifecycle status after the annulment
 * @param closureReason why it was closed, always CANCELLED here
 * @param completedAt moment the annulment closed the attempt
 */
public record AttemptAnnulmentResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        AttemptStatus status,
        @JsonProperty("closure_reason")
        String closureReason,
        @JsonProperty("completed_at")
        LocalDateTime completedAt) {
}
