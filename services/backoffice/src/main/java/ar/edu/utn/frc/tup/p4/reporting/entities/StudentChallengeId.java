package ar.edu.utn.frc.tup.p4.reporting.entities;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/**
 * Composite identifier of a challenge of a student in a course cohort.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class StudentChallengeId implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Unique identifier of the course/cohort. */
    private String courseId;

    /** Unique identifier of the student. */
    private String studentId;

    /** Unique identifier of the challenge. */
    private String challengeId;
}
