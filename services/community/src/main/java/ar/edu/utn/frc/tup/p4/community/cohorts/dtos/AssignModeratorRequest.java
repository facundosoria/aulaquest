package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/**
 * Body of {@code POST /cohorts/{cohortId}/moderators}.
 *
 * @param studentUserId student to designate as moderator
 * @param reason optional reason for the designation; blank is stored as null
 * @param expiresAt optional expiration, which must be in the future
 */
@SuppressWarnings("PMD.CommentSize")
public record AssignModeratorRequest(
        @NotNull(message = "student_user_id is required")
        @JsonProperty("student_user_id")
        UUID studentUserId,
        @Size(max = AssignModeratorRequest.MAX_REASON_LENGTH,
                message = "reason must not exceed 1000 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN, message = "reason must not contain NUL characters")
        @JsonProperty("reason")
        String reason,
        @Future(message = "expires_at must be in the future")
        @JsonProperty("expires_at")
        Instant expiresAt
) {

    /** Maximum reason length; the column is TEXT, so this is an API limit. */
    public static final int MAX_REASON_LENGTH = 1000;

    /** No NUL characters, which PostgreSQL rejects in TEXT columns. */
    public static final String NO_NUL_PATTERN = "[^\\x00]*";
}
