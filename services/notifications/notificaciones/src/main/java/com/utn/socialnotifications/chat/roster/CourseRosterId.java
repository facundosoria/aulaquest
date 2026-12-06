package com.utn.socialnotifications.chat.roster;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity of one student in one cohort.
 */
public final class CourseRosterId implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Cohort. */
    private UUID courseCohortId;

    /** Student. */
    private UUID studentId;

    /**
     * Required by JPA.
     */
    public CourseRosterId() {
        // Required by JPA.
    }

    /**
     * Creates the identity.
     *
     * @param cohortId cohort.
     * @param enrolledStudentId student.
     */
    public CourseRosterId(final UUID cohortId, final UUID enrolledStudentId) {
        this.courseCohortId = cohortId;
        this.studentId = enrolledStudentId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CourseRosterId that)) {
            return false;
        }
        return Objects.equals(courseCohortId, that.courseCohortId)
                && Objects.equals(studentId, that.studentId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(courseCohortId, studentId);
    }
}
