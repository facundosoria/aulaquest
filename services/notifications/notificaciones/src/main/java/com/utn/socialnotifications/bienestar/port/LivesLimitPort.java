package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the effective lives ceiling of one course from Courses.
 *
 * <p>The value is configuration, not account state: Courses resolves the cohort
 * override or the global Backoffice default. There is no local fallback.</p>
 */
public interface LivesLimitPort {

    /**
     * Reads the effective maximum number of lives of one course.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course.
     * @return maximum lives, or empty when Courses cannot answer.
     */
    Optional<Integer> maxLives(UUID courseId, UUID organizationId);
}
