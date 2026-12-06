package ar.edu.utn.frc.tup.p4.entities;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.UUID;

/**
 * Resolved membership of the authenticated user in a Course Cohort. Unlike
 * {@link CourseCohortProfessor} or {@link Enrollment}, this is a computed
 * domain value, not a persisted entity.
 */
@Getter
@AllArgsConstructor
public class CohortMembership {

    /** Course Cohort the membership refers to. */
    private final UUID courseCohortId;

    /** Status of the Course Cohort. */
    private final CohortStatus cohortStatus;

    /** Role resolved for the authenticated user in the cohort. */
    private final CohortMembershipRole role;

    /** Whether the authenticated user can read the cohort's information. */
    private final boolean canRead;

    /** Whether the authenticated user can write to the cohort's information. */
    private final boolean canWrite;

    /**
     * Creates a cohort membership without cohort status.
     * @param cohortId Course Cohort identifier
     * @param membershipRole resolved membership role
     * @param isCanRead whether the user has read access
     * @param isCanWrite whether the user has write access
     */
    public CohortMembership(UUID cohortId, CohortMembershipRole membershipRole, boolean isCanRead, boolean isCanWrite) {
        this(cohortId, null, membershipRole, isCanRead, isCanWrite);
    }
}
