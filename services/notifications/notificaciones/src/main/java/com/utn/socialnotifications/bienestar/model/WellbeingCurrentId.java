package com.utn.socialnotifications.bienestar.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of the running wellbeing row: one row per student and course.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingCurrentId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Student identifier. */
    private UUID studentId;

    /** Course identifier. */
    private UUID courseId;

    /**
     * Required by JPA.
     */
    public WellbeingCurrentId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param currentStudentId student identifier.
     * @param currentCourseId course identifier.
     */
    public WellbeingCurrentId(final UUID currentStudentId, final UUID currentCourseId) {
        this.studentId = currentStudentId;
        this.courseId = currentCourseId;
    }

    /**
     * Gets the student identifier.
     *
     * @return student identifier.
     */
    public UUID getStudentId() {
        return studentId;
    }

    /**
     * Gets the course identifier.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WellbeingCurrentId that)) {
            return false;
        }
        return Objects.equals(studentId, that.studentId) && Objects.equals(courseId, that.courseId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(studentId, courseId);
    }
}
