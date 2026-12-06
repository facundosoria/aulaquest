package com.utn.socialnotifications.bienestar.model;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of the daily wellbeing snapshot: one row per student, course and day.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingDailySnapshotId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Student identifier. */
    private UUID studentId;

    /** Course identifier. */
    private UUID courseId;

    /** Day of the snapshot in the course zone. */
    private LocalDate snapshotDate;

    /**
     * Required by JPA.
     */
    public WellbeingDailySnapshotId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param snapshotStudentId student identifier.
     * @param snapshotCourseId course identifier.
     * @param snapshotDay day of the snapshot.
     */
    public WellbeingDailySnapshotId(final UUID snapshotStudentId, final UUID snapshotCourseId,
                                    final LocalDate snapshotDay) {
        this.studentId = snapshotStudentId;
        this.courseId = snapshotCourseId;
        this.snapshotDate = snapshotDay;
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
     * Gets the snapshot day.
     *
     * @return day of the snapshot.
     */
    public LocalDate getSnapshotDate() {
        return snapshotDate;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WellbeingDailySnapshotId that)) {
            return false;
        }
        return Objects.equals(studentId, that.studentId)
                && Objects.equals(courseId, that.courseId)
                && Objects.equals(snapshotDate, that.snapshotDate);
    }

    @Override
    public int hashCode() {
        return Objects.hash(studentId, courseId, snapshotDate);
    }
}
