package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Course cohort item in the professor cohorts list as reported by Cursos
 * (US-7382 T01; {@code CourseCohortItemResponseDto}).
 *
 * <p>Wire names are declared per field: snake_case is the contract
 * and camelCase is tolerated. Unknown fields are ignored.</p>
 *
 * @param id             identifier of the course cohort
 * @param courseBaseName name of the course base
 * @param status         status of the cohort (e.g. ACTIVE)
 * @param startDate      start date of the cohort
 * @param endDate        end date of the cohort
 * @param professorRole  role of the professor in the cohort
 *                       (PROFESSOR, PROFESSOR_READ_ONLY or GESTOR)
 * @param invitationCode invitation code for student enrollment
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseCohortItemResponseDto(
        @JsonProperty("id") @JsonAlias({"cohortId", "cohort_id"})
        String id,

        @JsonProperty("course_base_name") @JsonAlias("courseBaseName")
        String courseBaseName,

        @JsonProperty("status")
        String status,

        @JsonProperty("start_date") @JsonAlias("startDate")
        String startDate,

        @JsonProperty("end_date") @JsonAlias("endDate")
        String endDate,

        @JsonProperty("professor_role") @JsonAlias("professorRole")
        String professorRole,

        @JsonProperty("invitation_code") @JsonAlias("invitationCode")
        String invitationCode
) {
}
