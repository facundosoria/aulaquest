package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;

import java.util.Optional;

/**
 * Resolves the Git configuration of an attempt or a challenge by its authorized
 * cohort. The cohort is mandatory: a missing or unknown cohort is never replaced
 * by a course or by properties, so a workspace can never be created or read in
 * another organization by accident.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseGitConfigResolver {

    /**
     * Utility class: not instantiable.
     */
    private CourseGitConfigResolver() {
        // no instances
    }

    /**
     * Resolves the Git configuration by cohort.
     * @param port the port the configuration is read from
     * @param cohortId the course cohort identifier, may be null or blank
     * @return the resolved Git configuration, or empty when the cohort is absent or unknown
     */
    public static Optional<GitCourseConfig> resolve(CourseGitConfigPort port, String cohortId) {
        if (cohortId == null || cohortId.isBlank()) {
            return Optional.empty();
        }
        return port.findByCohortId(cohortId);
    }
}
