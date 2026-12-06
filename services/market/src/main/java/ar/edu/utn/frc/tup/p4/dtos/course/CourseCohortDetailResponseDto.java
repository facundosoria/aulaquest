package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Course cohort as reported by Cursos {@code GET /course-cohorts/{id}}
 * (Task #9331): only the fields Mercado reads to cut offer publications at
 * the cohort end.
 *
 * <p>Wire names are snake_case and declared per field. The end date is kept
 * as text so the client decides how a malformed value fails. Unknown fields
 * are ignored.</p>
 *
 * @param id            identifier of the course cohort
 * @param status        status of the cohort (e.g. ACTIVE)
 * @param endDate       inclusive end date of the cohort, ISO {@code yyyy-MM-dd}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseCohortDetailResponseDto(
        @JsonProperty("id")
        String id,

        @JsonProperty("status")
        String status,

        @JsonProperty("end_date")
        String endDate
) {
}
