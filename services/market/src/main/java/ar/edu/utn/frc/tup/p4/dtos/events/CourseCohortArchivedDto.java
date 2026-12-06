package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain payload for {@code COURSE_COHORT_ARCHIVED} on {@code courses.events}
 * (contratos-kafka v8, DEC-029 D24, US-9476 T02). Courses also sends
 * {@code actor_id}, which Market does not use: unknown fields are ignored.
 *
 * @param courseCohortId the archived course cohort, matching courseId
 * @param courseBaseId the base course the cohort belongs to
 * @param archivedAt instant when Cursos archived the cohort
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"course_cohort_id", "course_base_id", "archived_at"})
public record CourseCohortArchivedDto(
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        @JsonProperty("course_base_id")
        UUID courseBaseId,
        @JsonProperty("archived_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant archivedAt
) {
}
