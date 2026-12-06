package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Credential group with its response-time counts.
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
public record TeacherGitCredentialGroupResponse(
        @JsonProperty("group_id") UUID groupId,
        @JsonProperty("name") String name,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("credential_count") long credentialCount,
        @JsonProperty("active_count") long activeCount,
        @JsonProperty("expired_count") long expiredCount,
        @JsonProperty("revoked_count") long revokedCount,
        @JsonProperty("pending_bootstrap_count") long pendingBootstrapCount) {
}
