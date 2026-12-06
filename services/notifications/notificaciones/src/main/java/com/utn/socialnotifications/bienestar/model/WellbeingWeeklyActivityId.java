package com.utn.socialnotifications.bienestar.model;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of the weekly activity: one row per student, course and calendar week.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingWeeklyActivityId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Student identifier. */
    private UUID studentId;

    /** Course identifier. */
    private UUID courseId;

    /** Monday that starts the calendar week. */
    private LocalDate weekStart;

    /**
     * Required by JPA.
     */
    public WellbeingWeeklyActivityId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param activityStudentId student identifier.
     * @param activityCourseId course identifier.
     * @param activityWeekStart Monday of the week.
     */
    public WellbeingWeeklyActivityId(final UUID activityStudentId, final UUID activityCourseId,
                                     final LocalDate activityWeekStart) {
        this.studentId = activityStudentId;
        this.courseId = activityCourseId;
        this.weekStart = activityWeekStart;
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

    /**
     * Gets the Monday of the week.
     *
     * @return week start.
     */
    public LocalDate getWeekStart() {
        return weekStart;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WellbeingWeeklyActivityId that)) {
            return false;
        }
        return Objects.equals(studentId, that.studentId)
                && Objects.equals(courseId, that.courseId)
                && Objects.equals(weekStart, that.weekStart);
    }

    @Override
    public int hashCode() {
        return Objects.hash(studentId, courseId, weekStart);
    }
}
