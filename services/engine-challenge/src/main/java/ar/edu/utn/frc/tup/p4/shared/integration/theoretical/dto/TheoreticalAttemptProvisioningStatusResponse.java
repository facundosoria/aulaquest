package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Tema 04's confirmation of an opened attempt.
 *
 * @param attemptId remote attempt identifier
 * @param theoreticalChallengeId challenge assigned by Tema 04
 * @param studentId remote attempt owner
 * @param closesAt remote deadline, absent when open-ended
 * @param finalized whether the remote attempt is finalized
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalAttemptProvisioningStatusResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("theoretical_challenge_id")
        UUID theoreticalChallengeId,

        @JsonProperty("student_id")
        String studentId,

        @JsonProperty("closes_at")
        Instant closesAt,

        @JsonProperty("finalized")
        boolean finalized) {
    /** Checks the original opening data and remote lifecycle.
     * @param request expected identity, owner and deadline
     * @return whether the same attempt remains open with the requested data
     */
    public boolean confirms(TheoreticalAttemptCreationRequest request) {
        return request.attemptId().equals(attemptId)
                && request.theoreticalChallengeId().equals(theoreticalChallengeId)
                && request.studentId().equals(studentId)
                && !finalized
                && Objects.equals(microseconds(request.closesAt()), microseconds(closesAt));
    }

    private static Instant microseconds(Instant deadline) {
        // Tema 04 persists deadlines at PostgreSQL microsecond precision.
        return deadline == null ? null : deadline.truncatedTo(ChronoUnit.MICROS);
    }
}
