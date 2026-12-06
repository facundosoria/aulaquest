package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * @param studentId student identifier
 * @param courseId course or cohort identifier
 */
public record CourseStudentAccessRequest(
        @JsonProperty("student_id")
        UUID studentId,
        @JsonProperty("course_id")
        UUID courseId) {
}
