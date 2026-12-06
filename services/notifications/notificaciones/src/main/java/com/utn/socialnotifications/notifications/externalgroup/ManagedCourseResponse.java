package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * A course the professor teaches, with the state of its groups, for the invitation manager.
 *
 * @param courseId course.
 * @param courseName course name, or {@code null} when the course has not been named yet.
 * @param groups public view of its groups; secrets are never included.
 */
@SuppressWarnings("PMD.CommentSize")
public record ManagedCourseResponse(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("course_name") String courseName,
        @JsonProperty("groups") ExternalGroupView groups) {
}
