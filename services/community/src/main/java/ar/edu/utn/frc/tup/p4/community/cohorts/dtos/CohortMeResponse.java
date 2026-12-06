package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Caller view of a cohort community ({@code GET /cohorts/{cohortId}/me}): the
 * effective wire role, the moderation/read-only flags and the D8 matrix.
 *
 * <p>{@code cohort_role} is the wire role, not the internal one:
 * {@code STUDENT_MODERATOR} is never serialized; a student moderator is sent
 * as {@code STUDENT} with {@code is_cohort_moderator = true}. {@code NONE}
 * never reaches the API either: non-members get 403 before this view exists.
 *
 * @param userId authenticated user
 * @param cohortId cohort the view belongs to
 * @param cohortRole {@code STUDENT | PROFESSOR | PROFESSOR_READ_ONLY | GESTOR | ADMIN}
 * @param isCohortModerator true when an active student moderator assignment applies
 * @param isReadOnly true when the community is archived
 * @param permissions D8 permission matrix of the effective role
 */

@SuppressWarnings("PMD.CommentSize")
public record CohortMeResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("cohort_role") String cohortRole,
        @JsonProperty("is_cohort_moderator") boolean isCohortModerator,
        @JsonProperty("is_read_only") boolean isReadOnly,
        @JsonProperty("permissions") CohortPermissionsResponse permissions
) {
}
