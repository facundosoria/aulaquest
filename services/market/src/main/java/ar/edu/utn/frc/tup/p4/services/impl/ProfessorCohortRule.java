package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;

/**
 * Domain rule determining whether a professor cohort assignment from Cursos
 * opens a market for the professor (US-7373 T05).
 *
 * <p>A cohort assignment opens a market when:</p>
 * <ul>
 *   <li>The cohort ID is non-null and non-blank.</li>
 *   <li>The cohort status is {@link CohortStatus#ACTIVE}, ignoring case.</li>
 *   <li>The professor role is {@link MembershipRole#PROFESSOR} or
 *   {@link MembershipRole#PROFESSOR_READ_ONLY}, ignoring case.
 *   {@link MembershipRole#GESTOR} and any other roles are dropped.</li>
 * </ul>
 */
final class ProfessorCohortRule {

    private ProfessorCohortRule() {
        // utility class
    }

    /**
     * Checks whether a professor cohort assignment is active and grants
     * professor access (either read-write or read-only).
     *
     * @param cohort cohort item to check
     * @return {@code true} when the cohort opens a market for the professor
     */
    static boolean isValidProfessorCohort(CourseCohortItemResponseDto cohort) {
        return cohort != null
                && cohort.id() != null
                && !cohort.id().isBlank()
                && isActive(cohort.status())
                && isProfessorRole(cohort.professorRole());
    }

    /**
     * Checks whether the cohort status is {@link CohortStatus#ACTIVE},
     * ignoring case. The value is compared as Cursos sent it: it is not
     * trimmed.
     *
     * @param status wire status string
     * @return {@code true} if active
     */
    static boolean isActive(String status) {
        return CohortStatus.ACTIVE.name().equalsIgnoreCase(status);
    }

    /**
     * Checks whether the role is {@link MembershipRole#PROFESSOR} or
     * {@link MembershipRole#PROFESSOR_READ_ONLY}, ignoring case. The value
     * is compared as Cursos sent it: it is not trimmed.
     *
     * @param role wire role string
     * @return {@code true} if assigned as professor
     */
    static boolean isProfessorRole(String role) {
        return MembershipRole.PROFESSOR.name().equalsIgnoreCase(role)
                || MembershipRole.PROFESSOR_READ_ONLY.name().equalsIgnoreCase(role);
    }

    /**
     * Checks whether the professor role grants management (write) access.
     *
     * @param role role name already in upper case, as the market shows it
     * @return {@code true} only for {@link MembershipRole#PROFESSOR}
     */
    static boolean canManage(String role) {
        return MembershipRole.PROFESSOR.name().equals(role);
    }
}
