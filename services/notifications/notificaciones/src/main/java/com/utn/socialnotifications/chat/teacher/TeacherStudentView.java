package com.utn.socialnotifications.chat.teacher;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import java.util.UUID;

/**
 * A student a teacher can contact, with the course and cohort details that link them (HU3/4, T06; L2/L3).
 *
 * @param userId student identifier.
 * @param courseId course (cohort) that links the teacher and the student.
 * @param status current state of that course.
 * @param fullName display name resolved from the Users directory.
 * @param firstNames given names of the student.
 * @param lastNames family names of the student.
 * @param parentCourseId parent or base course identifier, when available.
 * @param cohortName visible cohort or commission name (e.g. 'Grupo 1').
 * @param courseDisplayName visible course/subject name (e.g. 'Programacion').
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherStudentView(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("status") CourseStatus status,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("parent_course_id") UUID parentCourseId,
        @JsonProperty("cohort_name") String cohortName,
        @JsonProperty("course_display_name") String courseDisplayName) {

    /**
     * Backwards-compatible constructor for 4 parameters.
     *
     * @param studentUserId student identifier.
     * @param studentCourseId course identifier.
     * @param courseStatus course status.
     * @param displayName display name.
     */
    public TeacherStudentView(final UUID studentUserId, final UUID studentCourseId,
                              final CourseStatus courseStatus, final String displayName) {
        this(studentUserId, studentCourseId, courseStatus, displayName, null, null, null, null, null);
    }
}
