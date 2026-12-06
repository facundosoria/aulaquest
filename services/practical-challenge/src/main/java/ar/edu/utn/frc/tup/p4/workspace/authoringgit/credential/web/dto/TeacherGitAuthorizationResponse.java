package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata of a teacher device authorization. It never carries the bearer or
 * its hash.
 *
 * @param authorizationId identifier of the authorization
 * @param deviceLabel label the professor gave the device
 * @param createdAt instant the credential was issued
 * @param lastUsedAt instant the credential was last accepted, null until used
 * @param expiresAt instant the credential stops being valid
 * @param revokedAt instant the professor revoked it, null while active
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitAuthorizationResponse(
        @JsonProperty("authorization_id") UUID authorizationId,
        @JsonProperty("device_label") String deviceLabel,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("last_used_at") Instant lastUsedAt,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("revoked_at") Instant revokedAt) {
}
