package ar.edu.utn.frc.tup.p4.challenges.model;

import org.springframework.web.bind.annotation.BindParam;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Query parameters of the challenge list beyond status, type, difficulty and paging.
 * Absent flags are false and an absent or blank {@code search} restricts nothing.
 *
 * @param includeArchived whether archived identities are included
 * @param search text matched, ignoring case, against the current title and description
 * @param mandatoryOnly whether only mandatory challenges are listed
 * @param hasContent true for challenges with confirmed content, false for those without
 * @param courseCohortId course cohort whose challenges are listed, in canonical text; null when absent
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeListQuery(
        @Schema(description = "Include archived identities", defaultValue = "false") Boolean includeArchived,
        @Schema(description = "Text matched, ignoring case, against the current title and description."
                + " At most 100 characters") String search,
        @Schema(description = "List only mandatory challenges", defaultValue = "false") Boolean mandatoryOnly,
        @Schema(description = "true lists challenges with confirmed content, false those without."
                + " Absent lists both") Boolean hasContent,
        @BindParam("course_cohort_id")
        @Schema(description = "Course cohort whose challenges are listed. The caller must teach it; "
                + "absent lists the caller's own challenges") String courseCohortId) {

    /** Treats an absent flag as false, so callers never handle null. */
    public ChallengeListQuery {
        includeArchived = Boolean.TRUE.equals(includeArchived);
        mandatoryOnly = Boolean.TRUE.equals(mandatoryOnly);
    }
}
