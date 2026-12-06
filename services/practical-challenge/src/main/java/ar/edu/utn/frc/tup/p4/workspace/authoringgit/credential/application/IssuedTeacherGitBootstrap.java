package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Bootstrap just issued to the authenticated professor. The clear code exists
 * only in this value and in the command shown once.
 *
 * @param bootstrapId identifier of the bootstrap row
 * @param bootstrapCode clear one-use bootstrap
 * @param challengeId challenge the bootstrap is bound to
 * @param repositoryUrl exact canonical repository URL of the challenge
 * @param repositorySlug standard repository name used as the local clone folder
 * @param expiresAt instant the bootstrap stops being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record IssuedTeacherGitBootstrap(
        UUID bootstrapId,
        String bootstrapCode,
        String challengeId,
        String repositoryUrl,
        String repositorySlug,
        Instant expiresAt) {

    /**
     * Redacts the show-once code so an accidental log never leaks it.
     * @return the safe textual form
     */
    @Override
    public String toString() {
        return "IssuedTeacherGitBootstrap[bootstrapId=" + bootstrapId + ", bootstrapCode=REDACTED, challengeId="
                + challengeId + ", repositoryUrl=" + repositoryUrl + ", repositorySlug=" + repositorySlug
                + ", expiresAt=" + expiresAt + "]";
    }
}
