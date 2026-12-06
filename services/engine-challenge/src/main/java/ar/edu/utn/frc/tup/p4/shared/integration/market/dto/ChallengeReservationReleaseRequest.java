package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Accounting release request for one attempt whose activation was explicitly refused.
 *
 * @param attemptId attempt whose reservation is released; it must match the path
 * @param studentId student that owns the account and the attempt
 * @param releaseKey identity of this release decision, persisted by Motor and reused by every
 *     retry until Accounting acknowledges
 * @param reservationGeneration round being released; Accounting treats an older or newer round
 *     as an already-released no-op
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeReservationReleaseRequest(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("student_id")
        String studentId,

        @JsonProperty("release_key")
        UUID releaseKey,

        @JsonProperty("reservation_generation")
        int reservationGeneration) {
}
