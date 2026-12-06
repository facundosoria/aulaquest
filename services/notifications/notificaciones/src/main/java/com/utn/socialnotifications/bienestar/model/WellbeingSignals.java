package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Latest known value of every external signal that feeds the wellbeing score, per student and course.
 *
 * <p>This service is not the owner of any of these values: they are written from consumed events and,
 * for the lives ceiling, from the effective course parameter. Each source keeps its own timestamp so
 * a late event never overwrites a newer value, which makes ingestion tolerant to out-of-order
 * delivery.</p>
 */
@Entity
@Table(name = "wellbeing_signals")
@IdClass(WellbeingSignalsId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingSignals {

    /** Shared message for a missing event moment. */
    private static final String HAPPENS_AT_REQUIRED = "happensAt must not be null";

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** False once the student left the course; logical baja, rows are never deleted. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** Moment of the current enrollment, used as the start of the constancy window. */
    @Column(name = "enrolled_at")
    private Instant enrolledAt;

    /** Mandatory challenges already completed by the student. */
    @Column(name = "mandatory_completed")
    private Integer mandatoryCompleted;

    /** Mandatory challenges available to the student today. */
    @Column(name = "mandatory_available")
    private Integer mandatoryAvailable;

    /** Optional challenges available to the student today. */
    @Column(name = "optional_available")
    private Integer optionalAvailable;

    /** Experience earned inside the recent window defined by the module team (two weeks). */
    @Column(name = "xp_recent")
    private Integer xpRecent;

    /** Course percentile of the student, zero to one hundred; null when the course has fewer than ten students. */
    @Column(name = "percentile")
    private Integer percentile;

    /** Median experience of the course, the plan B when there is no percentile. */
    @Column(name = "xp_median_course")
    private Integer xpMedianCourse;

    /** Lives available right now. */
    @Column(name = "lives_current")
    private Integer livesCurrent;

    /** Course lives ceiling. */
    @Column(name = "lives_max")
    private Integer livesMax;

    /** True while the student never lost a life in this course; only used by the promotion message. */
    @Column(name = "never_lost_life")
    private Boolean neverLostLife;

    /** Reception of the last progress signal (challenges and roadmap availability). */
    @Column(name = "progress_updated_at")
    private Instant progressUpdatedAt;

    /** Reception of the last experience signal (ranking). */
    @Column(name = "xp_updated_at")
    private Instant xpUpdatedAt;

    /** Reception of the last lives signal (accounting). */
    @Column(name = "lives_updated_at")
    private Instant livesUpdatedAt;

    /** Reception of the last membership signal (enrollment or baja). */
    @Column(name = "membership_updated_at")
    private Instant membershipUpdatedAt;

    /** Moment of the latest accepted change, whatever its source. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingSignals() {
        // Required by JPA.
    }

    /**
     * Creates the row for a student enrolled in a course.
     *
     * @param signalStudentId student identifier.
     * @param signalCourseId course identifier.
     * @param createdAt creation moment.
     */
    public WellbeingSignals(final UUID signalStudentId, final UUID signalCourseId, final Instant createdAt) {
        this.studentId = Objects.requireNonNull(signalStudentId, "signalStudentId must not be null");
        this.courseId = Objects.requireNonNull(signalCourseId, "signalCourseId must not be null");
        this.active = true;
        this.updatedAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.membershipUpdatedAt = createdAt;
        this.enrolledAt = createdAt;
    }

    /**
     * Applies a progress signal, ignoring it when it is not newer than the stored one.
     *
     * @param completed mandatory challenges completed; null keeps the previous value.
     * @param available mandatory challenges available today; null keeps the previous value.
     * @param optional optional challenges available today; null keeps the previous value.
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean applyProgress(final Integer completed, final Integer available, final Integer optional,
                                 final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (progressUpdatedAt != null && happensAt.isBefore(progressUpdatedAt)) {
            return false;
        }
        if (completed != null) {
            this.mandatoryCompleted = completed;
        }
        if (available != null) {
            this.mandatoryAvailable = available;
        }
        if (optional != null) {
            this.optionalAvailable = optional;
        }
        this.progressUpdatedAt = happensAt;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Applies a ranking signal, ignoring it when it is not newer than the stored one.
     *
     * @param recent recent experience; null keeps the previous value.
     * @param coursePercentile percentile of the course; null is a real value meaning the course is small.
     * @param median median experience of the course; null keeps the previous value.
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean applyXp(final Integer recent, final Integer coursePercentile, final Integer median,
                           final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (xpUpdatedAt != null && happensAt.isBefore(xpUpdatedAt)) {
            return false;
        }
        if (recent != null) {
            this.xpRecent = recent;
        }
        this.percentile = coursePercentile;
        if (median != null) {
            this.xpMedianCourse = median;
        }
        this.xpUpdatedAt = happensAt;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Applies a lives signal, ignoring it when it is not newer than the stored one.
     *
     * @param current lives available right now; null keeps the previous value.
     * @param maximum course lives ceiling; null keeps the previous value.
     * @param neverLost true while the student never lost a life; null keeps the previous value.
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean applyLives(final Integer current, final Integer maximum, final Boolean neverLost,
                              final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (livesUpdatedAt != null && happensAt.isBefore(livesUpdatedAt)) {
            return false;
        }
        if (current != null) {
            this.livesCurrent = current;
        }
        if (maximum != null) {
            this.livesMax = maximum;
        }
        if (neverLost != null) {
            this.neverLostLife = neverLost;
        }
        this.livesUpdatedAt = happensAt;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Updates the lives ceiling without touching the current balance.
     *
     * @param maximum effective maximum lives; null or negative is ignored.
     * @param happensAt moment the configuration was read.
     * @return true when the ceiling changed.
     */
    public boolean applyLivesMax(final Integer maximum, final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (maximum == null || maximum < 0 || Objects.equals(this.livesMax, maximum)) {
            return false;
        }
        this.livesMax = maximum;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Applies an enrollment, ignoring it when it is not newer than the stored membership.
     *
     * @param happensAt moment of the enrollment.
     * @return true when the signal was accepted.
     */
    public boolean enroll(final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (membershipUpdatedAt != null && happensAt.isBefore(membershipUpdatedAt)) {
            return false;
        }
        this.enrolledAt = happensAt;
        this.active = true;
        this.membershipUpdatedAt = happensAt;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Applies a baja, ignoring it when it is not newer than the stored membership.
     *
     * @param happensAt moment of the baja.
     * @return true when the signal was accepted.
     */
    public boolean deactivate(final Instant happensAt) {
        Objects.requireNonNull(happensAt, HAPPENS_AT_REQUIRED);
        if (membershipUpdatedAt != null && happensAt.isBefore(membershipUpdatedAt)) {
            return false;
        }
        this.active = false;
        this.membershipUpdatedAt = happensAt;
        this.updatedAt = happensAt;
        return true;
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
     * Returns whether the student is still enrolled.
     *
     * @return true while the row is active.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Gets the enrollment moment.
     *
     * @return enrollment moment or null when unknown.
     */
    public Instant getEnrolledAt() {
        return enrolledAt;
    }

    /**
     * Gets the completed mandatory challenges.
     *
     * @return count or null when unknown.
     */
    public Integer getMandatoryCompleted() {
        return mandatoryCompleted;
    }

    /**
     * Gets the available mandatory challenges.
     *
     * @return count or null when unknown.
     */
    public Integer getMandatoryAvailable() {
        return mandatoryAvailable;
    }

    /**
     * Gets the available optional challenges.
     *
     * @return count or null when unknown.
     */
    public Integer getOptionalAvailable() {
        return optionalAvailable;
    }

    /**
     * Gets the recent experience.
     *
     * @return experience or null when unknown.
     */
    public Integer getXpRecent() {
        return xpRecent;
    }

    /**
     * Gets the course percentile.
     *
     * @return percentile or null when the course is small or the data is unknown.
     */
    public Integer getPercentile() {
        return percentile;
    }

    /**
     * Gets the median experience of the course.
     *
     * @return median or null when unknown.
     */
    public Integer getXpMedianCourse() {
        return xpMedianCourse;
    }

    /**
     * Gets the current lives.
     *
     * @return lives or null when unknown.
     */
    public Integer getLivesCurrent() {
        return livesCurrent;
    }

    /**
     * Gets the lives ceiling.
     *
     * @return maximum lives or null when unknown.
     */
    public Integer getLivesMax() {
        return livesMax;
    }

    /**
     * Gets the never-lost-a-life flag.
     *
     * @return flag or null when unknown.
     */
    public Boolean getNeverLostLife() {
        return neverLostLife;
    }

    /**
     * Gets the reception of the last lives signal.
     *
     * @return instant or null when no lives signal was received.
     */
    public Instant getLivesUpdatedAt() {
        return livesUpdatedAt;
    }

    /**
     * Gets the reception of the last membership signal.
     *
     * @return instant or null when no membership signal was received.
     */
    public Instant getMembershipUpdatedAt() {
        return membershipUpdatedAt;
    }

    /**
     * Gets the moment of the latest accepted change.
     *
     * @return last update instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
