package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import java.util.UUID;

/**
 * Validates whether AI features are enabled for a course cohort through Courses.
 */
public interface CourseAiClient {

    /**
     * Determines whether AI is enabled for the given course cohort.
     * Fails closed: false on a null id, error, timeout or mismatched cohort.
     * @param courseCohortId course cohort identity
     * @param organizationId organization that owns the cohort
     * @return true if AI is enabled for the cohort; false otherwise
     */
    boolean isAiEnabled(UUID courseCohortId, UUID organizationId);
}
