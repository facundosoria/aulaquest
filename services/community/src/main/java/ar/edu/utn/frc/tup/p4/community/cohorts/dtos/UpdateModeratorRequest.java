package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Body of {@code PATCH /cohorts/{cohortId}/moderators/{studentUserId}}. The expiration is
 * mandatory so that sending only a reason can never clear it by accident; to make an
 * assignment indefinite, revoke it and designate the student again.
 *
 * @param expiresAt new expiration, which must be in the future
 * @param reason optional new reason for the designation; blank leaves the current one
 */
@SuppressWarnings("PMD.CommentSize")
public record UpdateModeratorRequest(
        @NotNull(message = "expires_at is required")
        @Future(message = "expires_at must be in the future")
        @JsonProperty("expires_at")
        Instant expiresAt,
        @Size(max = AssignModeratorRequest.MAX_REASON_LENGTH,
                message = "reason must not exceed 1000 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN, message = "reason must not contain NUL characters")
        @JsonProperty("reason")
        String reason
) {
}
