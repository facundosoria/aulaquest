package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Copy operation state shared with the frontend (F-07).
 *
 * <p>{@code destination_id} and {@code challenge_id} carry the same reserved
 * destination challenge. The second one is kept so the wire stays compatible
 * with the retired marketplace copy response; new consumers should read
 * {@code destination_id}. The same applies to {@code error} and
 * {@code error_code}.
 *
 * @param operationId operation identity
 * @param destinationId reserved destination challenge
 * @param challengeId same destination challenge, compatibility alias
 * @param status PENDING, COMPLETED or FAILED
 * @param sourceChallengeId origin challenge the copy was taken from
 * @param sourceVersion origin academic version number
 * @param error last sanitized failure, null unless failed
 * @param errorCode same failure code, compatibility alias
 * @param destinationCourseCohortId course cohort the copy landed in
 */
@SuppressWarnings("PMD.CommentSize")
public record CopyOperationResponse(
        @JsonProperty("operation_id")
        UUID operationId,

        @JsonProperty("destination_id")
        UUID destinationId,

        @JsonProperty("challenge_id")
        UUID challengeId,

        String status,

        @JsonProperty("source_challenge_id")
        UUID sourceChallengeId,

        @JsonProperty("source_version")
        Integer sourceVersion,

        String error,

        @JsonProperty("error_code")
        String errorCode,

        @JsonProperty("destination_course_cohort_id")
        UUID destinationCourseCohortId) {
}
