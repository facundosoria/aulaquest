package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain payload for {@code STUDENT_UNENROLLED} on {@code courses.events}
 * (US-8398 T03 / Task-8422), as agreed with Cursos in {@code tpi-course#193}:
 * Kafka key {@code enrollment_id}, producer {@code tema-02-cursos-matricula},
 * {@code event_version} 1 and the same {@code event_id} on every retry. The
 * {@code user_id} and {@code actor_id} aliases Cursos also serializes for
 * Notificaciones are not mapped: the canonical fields are the ones below, and
 * unknown fields are ignored so those aliases, or a field Cursos adds later,
 * do not send a valid event to the DLT.
 *
 * @param enrollmentId the withdrawn enrollment, also the Kafka key
 * @param courseCohortId the cohort the student left, matching courseId
 * @param studentId the student, the same UUID as the JWT {@code sub}
 * @param reason audit reason recorded by Cursos
 * @param performedByUserId user who performed the withdrawal
 * @param unenrolledAt instant when Cursos committed the withdrawal
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"enrollment_id", "course_cohort_id", "student_id", "reason",
        "performed_by_user_id", "unenrolled_at"})
public record StudentUnenrolledDto(
        @JsonProperty("enrollment_id")
        UUID enrollmentId,
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        @JsonProperty("student_id")
        UUID studentId,
        String reason,
        @JsonProperty("performed_by_user_id")
        UUID performedByUserId,
        @JsonProperty("unenrolled_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant unenrolledAt
) {
}
