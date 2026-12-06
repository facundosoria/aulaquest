package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Unfiltered summary of the caller's credentials in the current organization.
 *
 * @param totalCount every credential
 * @param activeCount not revoked and not expired
 * @param expiredCount not revoked and past its deadline
 * @param revokedCount revoked
 * @param groupCount live groups
 * @param pendingBootstrapCount live pending bootstraps
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitProfileSummary(long totalCount, long activeCount, long expiredCount, long revokedCount,
        long groupCount, long pendingBootstrapCount) {
}
