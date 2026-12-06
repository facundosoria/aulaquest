package com.utn.socialnotifications.bienestar.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of the AI scores: one row per student, course and attempt.
 */
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingAiScoreId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Student identifier. */
    private UUID studentId;

    /** Course identifier. */
    private UUID courseId;

    /** Attempt identifier. */
    private String attemptId;

    /**
     * Required by JPA.
     */
    public WellbeingAiScoreId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param scoreStudentId student identifier.
     * @param scoreCourseId course identifier.
     * @param scoreAttemptId attempt identifier.
     */
    public WellbeingAiScoreId(final UUID scoreStudentId, final UUID scoreCourseId,
                              final String scoreAttemptId) {
        this.studentId = scoreStudentId;
        this.courseId = scoreCourseId;
        this.attemptId = scoreAttemptId;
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
     * Gets the attempt identifier.
     *
     * @return attempt identifier.
     */
    public String getAttemptId() {
        return attemptId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WellbeingAiScoreId that)) {
            return false;
        }
        return Objects.equals(studentId, that.studentId)
                && Objects.equals(courseId, that.courseId)
                && Objects.equals(attemptId, that.attemptId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(studentId, courseId, attemptId);
    }
}
