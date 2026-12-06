package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Reply of {@code GET /api/course/course-cohorts/{id}/membership}, the
 * Cursos contract confirmed in tpi-course#87 (US-7343 T01).
 *
 * <p>Wire names are declared per field: snake_case is the contract and
 * camelCase is tolerated. Unknown fields are ignored. {@code cohortStatus}
 * and {@code role} keep the raw text, so an unknown value never fails the
 * parse; the client parses them with {@code CohortStatus.fromWire} and
 * {@code MembershipRole.fromWire}. A non-member has a {@code null} role.</p>
 *
 * @param courseCohortId cohort the reply is about
 * @param cohortStatus   raw status of the cohort
 * @param role           raw role of the user, {@code null} if not a member
 * @param canRead        read flag, {@code null} when absent
 * @param canWrite       write flag, {@code null} when absent; it may only
 *                       narrow the access the role gives
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CohortMembershipResponseDto(
        @JsonProperty("course_cohort_id") @JsonAlias("courseCohortId") String courseCohortId,
        @JsonProperty("cohort_status") @JsonAlias("cohortStatus") String cohortStatus,
        String role,
        @JsonProperty("can_read") @JsonAlias("canRead") Boolean canRead,
        @JsonProperty("can_write") @JsonAlias("canWrite") Boolean canWrite
) {
}
