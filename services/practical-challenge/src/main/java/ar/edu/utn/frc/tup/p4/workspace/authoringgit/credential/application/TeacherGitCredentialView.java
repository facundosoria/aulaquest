package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;

import java.time.Instant;
import java.util.UUID;

/**
 * Read model of one credential in the profile API.
 *
 * @param authorizationId credential id
 * @param deviceLabel device label
 * @param tokenPrefix first six bearer characters, null on legacy rows
 * @param challengeId challenge the credential is bound to
 * @param challengeTitle visible challenge title, or {@code null}
 * @param challengeAccessible whether the owner may currently view the challenge
 * @param groupId group id, or {@code null}
 * @param groupName group display name, or {@code null}
 * @param groupDeleted whether the group is archived
 * @param accessMode permissions
 * @param status derived status
 * @param createdAt issuance instant
 * @param lastUsedAt last successful authentication, or {@code null}
 * @param expiresAt deadline, or {@code null} when it never expires
 * @param revokedAt revocation instant, or {@code null}
 * @param historyComplete whether the full lifecycle was recorded
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitCredentialView(UUID authorizationId, String deviceLabel, String tokenPrefix,
        String challengeId, String challengeTitle, boolean challengeAccessible, UUID groupId, String groupName,
        boolean groupDeleted, TeacherGitAccessMode accessMode, TeacherGitCredentialStatus status,
        Instant createdAt, Instant lastUsedAt, Instant expiresAt, Instant revokedAt, boolean historyComplete) {
}
