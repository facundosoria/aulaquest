package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Unfiltered summary of the caller's credentials in the current organization.
 *
 * @param totalCount every credential
 * @param activeCount active credentials
 * @param expiredCount expired credentials
 * @param revokedCount revoked credentials
 * @param groupCount live groups
 * @param pendingBootstrapCount live pending bootstraps
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitProfileSummaryResponse(
        @JsonProperty("total_count") long totalCount,
        @JsonProperty("active_count") long activeCount,
        @JsonProperty("expired_count") long expiredCount,
        @JsonProperty("revoked_count") long revokedCount,
        @JsonProperty("group_count") long groupCount,
        @JsonProperty("pending_bootstrap_count") long pendingBootstrapCount) {
}
