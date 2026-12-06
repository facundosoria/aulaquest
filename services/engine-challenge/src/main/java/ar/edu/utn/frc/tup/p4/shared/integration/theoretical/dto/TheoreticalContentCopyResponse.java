package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Duplicated theoretical content reported by Tema 04, new or replayed.
 *
 * @param challengeId stable destination echoed by Teóricos
 * @param contentId duplicated content identity, present on success
 * @param authorId owner assigned to the copy
 */
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalContentCopyResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("content_id")
        String contentId,

        @JsonProperty("author_id")
        UUID authorId) {

    /**
     * Confirms the copy belongs to the expected destination and owner.
     * @param newChallengeId stable destination requested by the motor
     * @param targetProfessorId professor the copy was requested for
     * @return whether identity and ownership match
     */
    public boolean confirms(UUID newChallengeId, UUID targetProfessorId) {
        return challengeId() != null && challengeId().equals(newChallengeId)
                && authorId() != null && authorId().equals(targetProfessorId);
    }
}
