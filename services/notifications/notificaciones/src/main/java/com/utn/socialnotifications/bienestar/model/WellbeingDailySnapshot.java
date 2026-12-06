package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * One wellbeing point per student, course and day, used for the trend and the weekly comparison.
 *
 * <p>Every successful calculation upserts the row of its own day, so an event-driven recalculation
 * and the daily pass share the same point. The history starts when the feature is deployed; it is
 * not backfilled.</p>
 */
@Entity
@Table(name = "wellbeing_daily_snapshot")
@IdClass(WellbeingDailySnapshotId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingDailySnapshot {

    /** Length of the state column. */
    private static final int STATE_LENGTH = 10;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Day of the snapshot in the course zone. */
    @Id
    @Column(name = "snapshot_date", nullable = false, updatable = false)
    private LocalDate snapshotDate;

    /** Final score of the day. */
    @Column(name = "score", nullable = false)
    private int score;

    /** State of the day. */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = STATE_LENGTH)
    private WellbeingState state;

    /** Total experience at the moment of the snapshot; null when it is unknown. */
    @Column(name = "xp_total")
    private Long xpTotal;

    /** Creation moment. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last update moment. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingDailySnapshot() {
        // Required by JPA.
    }

    /**
     * Creates the snapshot of one day.
     *
     * @param snapshotStudentId student identifier.
     * @param snapshotCourseId course identifier.
     * @param snapshotDay day of the snapshot.
     * @param snapshotScore final score.
     * @param snapshotState state of the day.
     * @param snapshotXp total experience, or null.
     * @param snapshotCreatedAt creation moment.
     */
    public WellbeingDailySnapshot(final UUID snapshotStudentId, final UUID snapshotCourseId,
                                  final LocalDate snapshotDay, final int snapshotScore,
                                  final WellbeingState snapshotState, final Long snapshotXp,
                                  final Instant snapshotCreatedAt) {
        this.studentId = Objects.requireNonNull(snapshotStudentId, "studentId must not be null");
        this.courseId = Objects.requireNonNull(snapshotCourseId, "courseId must not be null");
        this.snapshotDate = Objects.requireNonNull(snapshotDay, "snapshotDate must not be null");
        this.createdAt = Objects.requireNonNull(snapshotCreatedAt, "createdAt must not be null");
        this.updatedAt = snapshotCreatedAt;
        this.score = snapshotScore;
        this.state = Objects.requireNonNull(snapshotState, "state must not be null");
        this.xpTotal = snapshotXp;
    }

    /**
     * Replaces the point with a newer calculation of the same day.
     *
     * @param newScore final score.
     * @param newState state of the day.
     * @param newXp total experience, or null to keep the previous value.
     * @param at update moment.
     */
    public void apply(final int newScore, final WellbeingState newState, final Long newXp,
                      final Instant at) {
        this.score = newScore;
        this.state = Objects.requireNonNull(newState, "state must not be null");
        if (newXp != null) {
            this.xpTotal = newXp;
        }
        this.updatedAt = Objects.requireNonNull(at, "updatedAt must not be null");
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

    /**
     * Gets the score.
     *
     * @return score of the day.
     */
    public int getScore() {
        return score;
    }

    /**
     * Gets the state.
     *
     * @return state of the day.
     */
    public WellbeingState getState() {
        return state;
    }

    /**
     * Gets the total experience.
     *
     * @return total experience, or null.
     */
    public Long getXpTotal() {
        return xpTotal;
    }

    /**
     * Gets the creation moment.
     *
     * @return creation moment.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the last update moment.
     *
     * @return last update moment.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
