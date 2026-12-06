package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code DELETE /cohorts/{cohortId}/moderators/{studentUserId}}.
 *
 * @param revocationReason required reason for the revocation
 */
@SuppressWarnings("PMD.CommentSize")
public record RevokeModeratorRequest(
        @NotBlank(message = "revocation_reason is required")
        @Size(max = AssignModeratorRequest.MAX_REASON_LENGTH,
                message = "revocation_reason must not exceed 1000 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN,
                message = "revocation_reason must not contain NUL characters")
        @JsonProperty("revocation_reason")
        String revocationReason
) {
}
