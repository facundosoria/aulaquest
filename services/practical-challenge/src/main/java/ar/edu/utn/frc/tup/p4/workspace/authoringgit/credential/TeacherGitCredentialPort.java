package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import java.util.Optional;

/**
 * Authenticates the opaque bearer credential of a teacher device on every
 * teacher Git operation.
 *
 * <p>The implementation validates the active hash, the expiry, the revocation
 * and the current creator ownership of the challenge on every call. It also
 * checks that the repository resolved for the challenge is still the exact
 * repository the credential was issued for. A blank, unknown, expired, revoked
 * or rebound credential is answered with an empty result, never with a
 * different failure that could leak which check failed.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TeacherGitCredentialPort {

    /**
     * Authenticates a bearer credential.
     * @param bearerToken the opaque credential presented by the Git client
     * @return the principal of an active credential bound to the current owner and repository,
     *         or empty when the credential is not usable
     */
    Optional<TeacherGitPrincipal> authenticate(String bearerToken);
}
