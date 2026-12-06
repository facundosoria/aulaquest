package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import java.time.Instant;
import java.util.UUID;

/**
 * Authenticated owner of a teacher Git device credential, as the teacher Git
 * proxy reads it on every Smart HTTP request.
 *
 * <p>The principal carries the canonical repository URL the credential was
 * issued for. The proxy must compare it with the URL it resolved for the
 * challenge, so a credential can never be replayed against another repository.
 *
 * @param authorizationId identifier of the device authorization
 * @param ownerUserId id of the professor that owns the challenge
 * @param challengeId id of the challenge the credential is bound to
 * @param deviceLabel label the professor gave the device, never trusted as hardware identity
 * @param canonicalRepositoryUrl exact repository URL the credential was issued for
 * @param expiresAt instant the credential stops being valid, null when it never expires
 * @param accessMode permissions the credential grants on the repository
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitPrincipal(
        UUID authorizationId,
        String ownerUserId,
        String challengeId,
        String deviceLabel,
        String canonicalRepositoryUrl,
        Instant expiresAt,
        TeacherGitAccessMode accessMode) {
}
