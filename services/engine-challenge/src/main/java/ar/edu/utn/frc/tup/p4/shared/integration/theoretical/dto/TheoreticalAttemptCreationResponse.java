package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Attempt identity and status returned by Tema 04 after opening.
 *
 * @param attemptId Motor attempt ID echoed by Tema 04
 * @param theoreticalChallengeId challenge whose attempt was opened
 * @param status remote attempt status
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalAttemptCreationResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("theoretical_challenge_id")
        UUID theoreticalChallengeId,

        @JsonProperty("status")
        String status) {
}
