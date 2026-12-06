package com.utn.socialnotifications.chat.teacher;

import io.swagger.v3.oas.annotations.Parameter;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query string of {@code GET /teacher/students}.
 *
 * @param scope listing scope; only {@code all} is supported.
 * @param parentCourseId optional filter by parent course (materia).
 * @param courseId optional filter by cohort/commission.
 * @param q optional search term for first name, last name or initial.
 * @param page optional zero-based page, defaults to {@code 0}.
 * @param size optional page size, defaults to {@code 20} and is capped at {@code 100}.
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherStudentListQuery(
        @Parameter(description = "Listing scope. Only all is supported.", example = "all")
        String scope,
        @Parameter(description = "Parent course identifier.", example = "55555555-5555-5555-5555-555555555555")
        @BindParam("parent_course_id") UUID parentCourseId,
        @Parameter(description = "Cohort or commission identifier.")
        @BindParam("course_id") UUID courseId,
        @Parameter(description = "Search by first name, last name or initial.")
        String q,
        @Parameter(description = "Zero-based page. Defaults to 0.")
        Integer page,
        @Parameter(description = "Page size. Defaults to 20, capped at 100.")
        Integer size) {
}
