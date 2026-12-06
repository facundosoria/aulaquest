package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Request to duplicate theoretical content for a cohort copy through the Gateway.
 * The source content travels in the route, the expected revision and the stable
 * destination travel in the body.
 *
 * @param sourceRevision expected origin revision, rejected with 409 when stale
 * @param newChallengeId stable destination identity owned by the motor
 * @param targetProfessorId professor the copy is requested for
 */
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalContentCopyRequest(
        @JsonProperty("source_revision")
        String sourceRevision,

        @JsonProperty("new_challenge_id")
        UUID newChallengeId,

        @JsonProperty("target_professor_id")
        UUID targetProfessorId) {
}
