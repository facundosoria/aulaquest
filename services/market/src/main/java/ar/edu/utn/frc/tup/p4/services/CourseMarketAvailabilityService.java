package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.CohortMembership;

/**
 * Service that guards operations by verifying if a course cohort market is
 * enabled (US-7362).
 *
 * <p>A course market is enabled if and only if the cohort status is
 * {@code ACTIVE}. If the cohort is {@code DRAFT}, {@code ARCHIVED}, has an
 * unknown status, or Cursos reports 404 (cohort missing or deactivated),
 * the market is considered disabled.</p>
 *
 * <p>Replaces the legacy local course closure guard (US-7362).</p>
 */
public interface CourseMarketAvailabilityService {

    /**
     * Requires the course market to be enabled (cohort is {@code ACTIVE}).
     *
     * <p>If enabled, returns the {@link CohortMembership} obtained from Cursos
     * so callers can reuse membership and role data without a second remote
     * call.</p>
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the user making the request
     * @return the cohort membership if the cohort is {@code ACTIVE}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException
     *         when the cohort is not {@code ACTIVE}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos fails or gives no decision
     */
    CohortMembership requireEnabled(String courseId, String userId);

    /**
     * Checks whether the course market is enabled (cohort is {@code ACTIVE}).
     *
     * <p>Returns {@code true} only if the cohort status is {@code ACTIVE}.
     * Does not throw {@code CourseMarketDisabledException}.</p>
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the user making the request
     * @return {@code true} if cohort is {@code ACTIVE}, {@code false} otherwise
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos fails or gives no decision
     */
    boolean isEnabled(String courseId, String userId);
}
