package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Teaching assignment returned by Courses for one user and course cohort.
 *
 * @param courseCohortId course cohort identifier
 * @param userId assigned user identifier
 * @param active whether the teaching assignment is active
 * @param role teaching role within the cohort
 */
public record CourseTeachingMembershipResponse(
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        @JsonProperty("user_id")
        UUID userId,
        boolean active,
        String role) {
}
