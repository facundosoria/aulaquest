package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Participant item in the cohort participants list as reported by Cursos
 * (US-9479 T02 / Task-9560).
 *
 * <p>Wire names are declared per field: snake_case is the contract
 * and camelCase is tolerated. Unknown fields are ignored.</p>
 *
 * @param userId   identifier of the participant user
 * @param fullName full name of the participant, used as display name
 *                 (US-9478 T04 / Task-9557); {@code null} when Cursos has none
 * @param role     role of the participant in the cohort (e.g. STUDENT)
 * @param status   validation status of the participant (e.g. VALIDATED)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CohortParticipantResponseDto(
        @JsonProperty("user_id") @JsonAlias("userId")
        String userId,

        @JsonProperty("full_name") @JsonAlias("fullName")
        String fullName,

        @JsonProperty("role")
        String role,

        @JsonProperty("status")
        String status
) {
}
