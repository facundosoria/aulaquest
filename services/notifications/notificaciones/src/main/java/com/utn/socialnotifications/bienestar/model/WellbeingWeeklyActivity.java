package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Calendar week where the student had at least one attempt or delivery of a challenge.
 *
 * <p>Only active weeks get a row: the absence of a row means the week counts as inactive, so weeks
 * before the enrollment of the student naturally stay out of the constancy window.</p>
 */
@Entity
@Table(name = "wellbeing_weekly_activity")
@IdClass(WellbeingWeeklyActivityId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingWeeklyActivity {

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Monday that starts the calendar week. */
    @Id
    @Column(name = "week_start", nullable = false, updatable = false)
    private LocalDate weekStart;

    /** True when the week counted at least one attempt or delivery. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** Number of challenge events counted in this week. */
    @Column(name = "activity_count", nullable = false)
    private int activityCount;

    /** Reception of the last signal for this week. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingWeeklyActivity() {
        // Required by JPA.
    }

    /**
     * Creates an active week.
     *
     * @param activityStudentId student identifier.
     * @param activityCourseId course identifier.
     * @param activityWeekStart Monday of the week.
     * @param seenAt reception moment.
     */
    public WellbeingWeeklyActivity(final UUID activityStudentId, final UUID activityCourseId,
                                   final LocalDate activityWeekStart, final Instant seenAt) {
        this.studentId = Objects.requireNonNull(activityStudentId, "activityStudentId must not be null");
        this.courseId = Objects.requireNonNull(activityCourseId, "activityCourseId must not be null");
        this.weekStart = Objects.requireNonNull(activityWeekStart, "activityWeekStart must not be null");
        this.updatedAt = Objects.requireNonNull(seenAt, "seenAt must not be null");
        this.active = true;
        this.activityCount = 1;
    }

    /**
     * Marks the week active again, refreshing the reception moment.
     *
     * @param seenAt reception moment.
     */
    public void markActive(final Instant seenAt) {
        this.active = true;
        this.updatedAt = Objects.requireNonNull(seenAt, "seenAt must not be null");
    }

    /**
     * Counts one challenge event in this week.
     *
     * @param seenAt reception moment.
     */
    public void recordActivity(final Instant seenAt) {
        this.activityCount++;
        markActive(seenAt);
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

    /**
     * Returns whether the week counted activity.
     *
     * @return true when the week is active.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Gets the number of challenge events counted in the week.
     *
     * @return activity count.
     */
    public int getActivityCount() {
        return activityCount;
    }

    /**
     * Gets the reception of the last signal for the week.
     *
     * @return last update instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
