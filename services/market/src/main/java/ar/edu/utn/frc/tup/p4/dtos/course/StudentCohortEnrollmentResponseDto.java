package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Enrollment of a student in a course cohort as reported by Cursos
 * (US-7382 T01; {@code StudentCohortEnrollmentDto}).
 *
 * <p>Wire names are declared per field: snake_case is the contract
 * and camelCase is tolerated. Unknown fields are ignored.</p>
 *
 * @param enrollmentId           identifier of the enrollment
 * @param cohortId               identifier of the course cohort
 * @param courseBaseName         name of the course base
 * @param courseBaseDescription  description of the course base
 * @param cohortStatus           status of the cohort (e.g. ACTIVE)
 * @param startDate              start date of the cohort
 * @param endDate                end date of the cohort
 * @param enrollmentStatus       status of the enrollment (e.g. VALIDATED)
 * @param enrolledDatetime       timestamp when the student enrolled
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StudentCohortEnrollmentResponseDto(
        @JsonProperty("enrollment_id") @JsonAlias("enrollmentId")
        String enrollmentId,

        @JsonProperty("cohort_id") @JsonAlias("cohortId")
        String cohortId,

        @JsonProperty("course_base_name") @JsonAlias("courseBaseName")
        String courseBaseName,

        @JsonProperty("course_base_description") @JsonAlias("courseBaseDescription")
        String courseBaseDescription,

        @JsonProperty("cohort_status") @JsonAlias("cohortStatus")
        String cohortStatus,

        @JsonProperty("start_date") @JsonAlias("startDate")
        String startDate,

        @JsonProperty("end_date") @JsonAlias("endDate")
        String endDate,

        @JsonProperty("enrollment_status") @JsonAlias("enrollmentStatus")
        String enrollmentStatus,

        @JsonProperty("enrolled_datetime") @JsonAlias("enrolledDatetime")
        String enrolledDatetime
) {
}
