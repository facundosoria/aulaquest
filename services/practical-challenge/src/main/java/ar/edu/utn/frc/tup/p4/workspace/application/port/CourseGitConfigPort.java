package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;

import java.util.Optional;
import java.util.UUID;

/**
 * Port that resolves the per-cohort Git configuration (U20). The cohort is the
 * reference of the assessment environment; the course remains only a fallback for
 * rows created before the cohort contract. It never returns credentials: the
 * configuration is provider, organization and base URL only.
 */
public interface CourseGitConfigPort {

    /**
     * Finds the Git configuration of a course. Kept for the rows and callers that
     * predate the cohort contract.
     * @param courseId the course identifier
     * @return the course Git configuration, or empty when the course is unknown
     */
    Optional<GitCourseConfig> findByCourseId(String courseId);

    /**
     * Finds the Git configuration of a cohort. Pending: the courses service read
     * contract does not exist yet, so the properties adapter answers the configured
     * organization for every cohort.
     * @param cohortId the course cohort identifier
     * @return the cohort Git configuration, or empty when the cohort is unknown
     */
    default Optional<GitCourseConfig> findByCohortId(String cohortId) {
        return Optional.empty();
    }

    /**
     * Finds the Git configuration of a cohort inside an already persisted
     * and trusted organization (the owner of the challenge), instead of
     * deriving it from the cohort. A foreign cohort is answered as unknown.
     * @param cohortId the course cohort identifier
     * @param organizationId the persisted owner to scope the read to
     * @return the cohort Git configuration, or empty when the cohort is unknown
     */
    default Optional<GitCourseConfig> findByCohortId(String cohortId, UUID organizationId) {
        return findByCohortId(cohortId);
    }
}
