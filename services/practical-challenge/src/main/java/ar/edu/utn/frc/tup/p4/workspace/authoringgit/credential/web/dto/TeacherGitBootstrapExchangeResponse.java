package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Result of a successful bootstrap exchange. The bearer is shown only here and
 * the response is never cached.
 *
 * @param authorizationId identifier of the created authorization
 * @param challengeId challenge the credential is bound to
 * @param bearerToken clear reusable credential, shown once
 * @param expiresAt instant the credential stops being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitBootstrapExchangeResponse(
        @JsonProperty("authorization_id") UUID authorizationId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("bearer_token") String bearerToken,
        @JsonProperty("expires_at") Instant expiresAt) {

    /**
     * Redacts the show-once bearer so an accidental log never leaks it.
     * @return the safe textual form
     */
    @Override
    public String toString() {
        return "TeacherGitBootstrapExchangeResponse[authorizationId=" + authorizationId + ", challengeId="
                + challengeId + ", bearerToken=REDACTED, expiresAt=" + expiresAt + "]";
    }
}
