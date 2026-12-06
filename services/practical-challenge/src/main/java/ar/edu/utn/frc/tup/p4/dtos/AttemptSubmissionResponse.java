package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Elapsed time is wall time between local attempt creation and submission.
 * @param attemptId the authorized attempt identifier
 * @param challengeId the challenge identifier
 * @param createdAt the local attempt creation time
 * @param elapsedToSubmissionMs wall time from creation to submission, or null when unavailable
 * @param filesAvailable whether the configured provider supports this authorized read
 * @param submittedAt the immutable submission time, when available
 * @param submittedSha the immutable submission commit
 * @param variantId the row id of the variant the attempt was drawn to; equals
 *     the challenge identifier when the challenge has no pool
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptSubmissionResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("submitted_sha") String submittedSha,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("elapsed_to_submission_ms") Long elapsedToSubmissionMs,
        @JsonProperty("files_available") boolean filesAvailable,
        @JsonProperty("variant_id") String variantId) {
}
