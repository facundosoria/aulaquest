package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Read model of one credential group with its response-time counts.
 *
 * @param groupId group id
 * @param name display name
 * @param createdAt creation instant
 * @param updatedAt last change instant
 * @param credentialCount every credential of the group
 * @param activeCount active credentials
 * @param expiredCount expired credentials
 * @param revokedCount revoked credentials
 * @param pendingBootstrapCount live pending bootstraps bound to the group
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitGroupView(UUID groupId, String name, Instant createdAt, Instant updatedAt,
        long credentialCount, long activeCount, long expiredCount, long revokedCount,
        long pendingBootstrapCount) {
}
