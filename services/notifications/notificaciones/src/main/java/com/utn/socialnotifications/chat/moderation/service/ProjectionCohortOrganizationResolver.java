package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * {@link CohortOrganizationResolver} backed by the local course projection.
 */
@Component
public final class ProjectionCohortOrganizationResolver implements CohortOrganizationResolver {

    /** Local copy of the courses, keyed by cohort. */
    private final CourseProjectionRepository courses;

    /**
     * Creates the resolver.
     *
     * @param courseRepository local course projection.
     */
    public ProjectionCohortOrganizationResolver(final CourseProjectionRepository courseRepository) {
        this.courses = courseRepository;
    }

    @Override
    public Optional<UUID> organizationOf(final String courseCohortId) {
        if (courseCohortId == null || courseCohortId.isBlank()) {
            return Optional.empty();
        }
        final UUID cohortId;
        try {
            cohortId = UUID.fromString(courseCohortId.trim());
        } catch (final IllegalArgumentException invalid) {
            return Optional.empty();
        }
        return courses.findById(cohortId).map(CourseProjection::getOrganizationId);
    }
}
