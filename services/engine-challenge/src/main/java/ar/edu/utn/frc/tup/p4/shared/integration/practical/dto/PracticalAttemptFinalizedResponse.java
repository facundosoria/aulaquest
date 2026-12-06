package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** Tema 05's authoritative submission timestamp for an attempt.
 * @param attemptId Motor attempt identifier
 * @param finalized whether the workspace was submitted
 * @param submissionDatetime time when Tema 05 froze the submission
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptFinalizedResponse(
        @JsonProperty("attempt_id") UUID attemptId,
        @JsonProperty("finalized") boolean finalized,
        @JsonProperty("submission_datetime") Instant submissionDatetime) {
}
