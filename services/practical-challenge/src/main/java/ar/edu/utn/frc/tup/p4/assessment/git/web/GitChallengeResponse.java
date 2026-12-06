package ar.edu.utn.frc.tup.p4.assessment.git.web;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * The single-use device proof challenge handed to the app (GIT-018, CON-209). The
 * challenge value is signed by the device key and answered on the next Git request;
 * it is short lived and consumed once.
 *
 * @param challengeId opaque identifier of the challenge
 * @param challenge value the app signs with its device key
 * @param expiresAt moment the challenge stops being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record GitChallengeResponse(@JsonProperty("challenge_id") String challengeId, String challenge,
        @JsonProperty("expires_at") Instant expiresAt) {
}
