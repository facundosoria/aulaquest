package com.utn.socialnotifications.chat.teacher;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import java.util.UUID;

/**
 * A course or cohort taught by the teacher (L2/L3).
 *
 * @param courseId cohort identifier.
 * @param displayName visible course or subject name.
 * @param parentCourseId parent course identifier.
 * @param cohortName visible cohort/commission name.
 * @param status course status.
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherCourseView(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("display_name") String displayName,
        @JsonProperty("parent_course_id") UUID parentCourseId,
        @JsonProperty("cohort_name") String cohortName,
        @JsonProperty("status") CourseStatus status) {
}
