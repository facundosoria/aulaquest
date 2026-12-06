package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Tema 05 copy answer, new or replayed.
 *
 * @param challengeId destination challenge echoed by Prácticos
 * @param repoUrl repository created for the destination
 * @param sourceRepo repository the copy came from
 * @param sourceCommit commit the copy came from
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalChallengeCopyResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("repo_url")
        String repoUrl,

        @JsonProperty("source_repo")
        String sourceRepo,

        @JsonProperty("source_commit")
        String sourceCommit) {

    /**
     * Confirms the copy belongs to the expected destination.
     * @param destinationChallengeId stable destination requested by the motor
     * @return whether the destination matches
     */
    public boolean confirms(UUID destinationChallengeId) {
        return challengeId() != null && challengeId().equals(destinationChallengeId);
    }
}
