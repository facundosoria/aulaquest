package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the visible course name owned by Courses.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseNamePort {

    /**
     * Reads the visible name of one course.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course, sent to Courses with the call.
     * @return visible name, or empty when Courses cannot answer.
     */
    Optional<String> courseName(UUID courseId, UUID organizationId);
}
