package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Tema 05 challenge copy request. The destination is the idempotency key:
 * replaying it returns the same copied repository.
 *
 * @param sourceChallengeId origin practical challenge
 * @param destinationChallengeId stable destination challenge owned by the motor
 * @param sourceRevision origin revision the copy was taken from
 * @param targetProfessorId professor the copy is requested for
 * @param destinationCourseCohortId course cohort the copy lands in; optional for Tema 05
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalChallengeCopyRequest(
        @JsonProperty("source_challenge_id")
        UUID sourceChallengeId,

        @JsonProperty("destination_challenge_id")
        UUID destinationChallengeId,

        @JsonProperty("source_revision")
        String sourceRevision,

        @JsonProperty("target_professor_id")
        UUID targetProfessorId,

        @JsonProperty("destination_course_cohort_id")
        UUID destinationCourseCohortId) {
}
