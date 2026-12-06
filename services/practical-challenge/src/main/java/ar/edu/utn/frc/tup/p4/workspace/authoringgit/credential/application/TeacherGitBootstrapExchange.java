package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Result of a successful bootstrap exchange. The bearer is returned only once,
 * in this response, and is never persisted in clear.
 *
 * @param authorizationId identifier of the created authorization
 * @param challengeId challenge the credential is bound to
 * @param bearerToken clear reusable credential, shown once
 * @param expiresAt instant the credential stops being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitBootstrapExchange(
        UUID authorizationId,
        String challengeId,
        String bearerToken,
        Instant expiresAt) {

    /**
     * Redacts the show-once bearer so an accidental log never leaks it.
     * @return the safe textual form
     */
    @Override
    public String toString() {
        return "TeacherGitBootstrapExchange[authorizationId=" + authorizationId + ", challengeId=" + challengeId
                + ", bearerToken=REDACTED, expiresAt=" + expiresAt + "]";
    }
}
