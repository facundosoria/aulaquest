package ar.edu.utn.frc.tup.p4.reporting.dtos.access;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Answer of course-service (T02) to
 * GET /course-cohorts/{id}/teaching-memberships/{userId}, read in snake_case.
 * The role is plain text, so a value that T02 adds later never breaks the read:
 * an unknown role simply is not a teacher role.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T02TeachingMembershipDto {

    /** Cohort the assignment belongs to. */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /** User holding the assignment. */
    @JsonProperty("user_id")
    private String userId;

    /** Whether the teaching assignment is active. */
    private Boolean active;

    /** Teaching role: GESTOR, PROFESSOR or PROFESSOR_READ_ONLY. */
    private String role;
}
