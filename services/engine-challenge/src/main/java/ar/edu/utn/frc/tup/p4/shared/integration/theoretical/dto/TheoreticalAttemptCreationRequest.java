package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Request to open a theoretical attempt through the Gateway.
 *
 * @param attemptId Motor attempt ID
 * @param theoreticalChallengeId Motor challenge ID
 * @param studentId student ID
 * @param closesAt opening deadline, absent while Motor does not define one
 * @param correctionDeadlineHours maximum hours for manual correction
 * @param onTimeLimit effective action at the time limit (SUBMIT, MARK_LATE or
 *     CLOSE), absent when the attempt is unlimited; mirrors ATTEMPT_EXPIRED
 */
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalAttemptCreationRequest(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("theoretical_challenge_id")
        UUID theoreticalChallengeId,

        @JsonProperty("student_id")
        String studentId,

        @JsonProperty("closes_at")
        Instant closesAt,

        @JsonProperty("correction_deadline_hours")
        Integer correctionDeadlineHours,

        @JsonProperty("on_time_limit")
        String onTimeLimit) {

    /**
     * Preserves backward compatibility for callers specifying neither correction deadline nor timeout policy.
     * @param attempt attempt identifier
     * @param challenge theoretical challenge identifier
     * @param student student identifier
     * @param deadline optional closes-at deadline
     */
    public TheoreticalAttemptCreationRequest(UUID attempt, UUID challenge, String student, Instant deadline) {
        this(attempt, challenge, student, deadline, null, null);
    }
}
