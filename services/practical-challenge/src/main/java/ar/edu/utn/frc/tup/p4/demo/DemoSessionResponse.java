package ar.edu.utn.frc.tup.p4.demo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The demo principal and the ids of the seeded data.
 * @param studentId the demo student
 * @param courseId the demo course
 * @param courseCohortId the demo cohort
 * @param challengeId the seeded challenge
 * @param roles the roles of the demo student
 */
public record DemoSessionResponse(@JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("course_cohort_id") String courseCohortId,
        @JsonProperty("challenge_id") String challengeId, String roles) {
}
