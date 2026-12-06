package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata of a device authorization. It never carries the bearer or its hash.
 *
 * @param authorizationId identifier of the authorization
 * @param deviceLabel label the professor gave the device
 * @param createdAt instant the credential was issued
 * @param lastUsedAt instant the credential was last accepted, null until used
 * @param expiresAt instant the credential stops being valid
 * @param revokedAt instant the professor revoked it, null while active
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitAuthorizationMetadata(
        UUID authorizationId,
        String deviceLabel,
        Instant createdAt,
        Instant lastUsedAt,
        Instant expiresAt,
        Instant revokedAt) {
}
