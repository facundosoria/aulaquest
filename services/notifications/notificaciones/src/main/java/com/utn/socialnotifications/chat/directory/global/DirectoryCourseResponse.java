package com.utn.socialnotifications.chat.directory.global;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One course of the caller, shown as a filter chip of the directory.
 *
 * @param courseId course (cohort) identifier, the value of {@code course_id} in the directory.
 * @param name visible name, {@code null} while Courses has not sent it.
 * @param role the caller's role in the course: {@code STUDENT} or {@code PROFESSOR}.
 */
@SuppressWarnings("PMD.CommentSize")
public record DirectoryCourseResponse(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("name") String name,
        @JsonProperty("role") String role) {
}
