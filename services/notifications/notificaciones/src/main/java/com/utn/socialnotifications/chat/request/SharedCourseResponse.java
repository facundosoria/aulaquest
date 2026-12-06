package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.course.repository.SharedCourseView;
import java.util.UUID;

/**
 * A course two people share, shown on a message request.
 *
 * @param courseId course (cohort) identifier.
 * @param name visible name, or the commission name when the course has no display name yet.
 */
public record SharedCourseResponse(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("name") String name) {

    /**
     * Maps a shared-course row.
     *
     * @param view projection row.
     * @return response.
     */
    static SharedCourseResponse from(final SharedCourseView view) {
        String name = view.getDisplayName();
        if (name == null || name.isBlank()) {
            name = view.getCohortName();
        }
        return new SharedCourseResponse(view.getCourseId(), name);
    }
}
