package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Credential metadata returned by the profile API. It never carries a bearer,
 * a hash, a repository URL or a command.
 *
 * @param authorizationId credential id
 * @param deviceLabel device label
 * @param tokenPrefix first six bearer characters, null on legacy rows
 * @param challengeId challenge binding
 * @param challengeTitle visible challenge title, or {@code null}
 * @param challengeAccessible whether the owner may currently view the challenge
 * @param group optional group object, or {@code null}
 * @param accessMode permissions
 * @param status derived status
 * @param createdAt issuance instant
 * @param lastUsedAt last successful authentication, or {@code null}
 * @param expiresAt deadline, or {@code null} when it never expires
 * @param revokedAt revocation instant, or {@code null}
 * @param historyComplete whether the full lifecycle was recorded
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitCredentialResponse(
        @JsonProperty("authorization_id") UUID authorizationId,
        @JsonProperty("device_label") String deviceLabel,
        @JsonProperty("token_prefix") String tokenPrefix,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("challenge_title") String challengeTitle,
        @JsonProperty("challenge_accessible") boolean challengeAccessible,
        @JsonProperty("group") TeacherGitCredentialGroupRefResponse group,
        @JsonProperty("access_mode") String accessMode,
        @JsonProperty("status") String status,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("last_used_at") Instant lastUsedAt,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("revoked_at") Instant revokedAt,
        @JsonProperty("history_complete") boolean historyComplete) {
}
