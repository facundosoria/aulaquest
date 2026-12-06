package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Tutor usage evaluation of one attempt, per student and course.
 *
 * <p>A row starts as {@link AiScoreStatus#PENDING} when the evaluation is deferred, becomes
 * {@link AiScoreStatus#EMITTED} when the score arrives, turns into {@link AiScoreStatus#MODIFIED} if
 * it is later corrected and into {@link AiScoreStatus#NOT_EVALUATED} when the evaluation produced no
 * score (no usable tutor chat or retries exhausted). Late events are ignored: the row keeps the
 * newest version it ever accepted.</p>
 */
@Entity
@Table(name = "wellbeing_ai_scores")
@IdClass(WellbeingAiScoreId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingAiScore {

    /** Length of the attempt identifier. */
    private static final int IDENTIFIER_LENGTH = 120;

    /** Length of the status column. */
    private static final int STATUS_LENGTH = 16;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Attempt identifier: the LLM contract keys every evaluation by attempt. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String attemptId;

    /** Tutor usage score, zero to one hundred; null while pending or not evaluated. */
    @Column(name = "score")
    private Integer score;

    /** Current lifecycle status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AiScoreStatus status;

    /** Moment the score was issued; null while pending or not evaluated. */
    @Column(name = "issued_at")
    private Instant issuedAt;

    /** Reception of the last accepted signal for this attempt. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingAiScore() {
        // Required by JPA.
    }

    /**
     * Creates a pending row.
     *
     * @param scoreStudentId student identifier.
     * @param scoreCourseId course identifier.
     * @param scoreAttemptId attempt identifier.
     * @param createdAt moment the deferral was received.
     */
    public WellbeingAiScore(final UUID scoreStudentId, final UUID scoreCourseId,
                            final String scoreAttemptId, final Instant createdAt) {
        this.studentId = Objects.requireNonNull(scoreStudentId, "scoreStudentId must not be null");
        this.courseId = Objects.requireNonNull(scoreCourseId, "scoreCourseId must not be null");
        this.attemptId = Objects.requireNonNull(scoreAttemptId, "scoreAttemptId must not be null");
        this.status = AiScoreStatus.PENDING;
        this.updatedAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    /**
     * Applies a deferral, ignoring it when it is not newer than the stored signal.
     *
     * <p>The previous score and issue moment are kept but ignored while the status is
     * {@link AiScoreStatus#PENDING}; only the status decides whether the row counts.</p>
     *
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean markPending(final Instant happensAt) {
        Objects.requireNonNull(happensAt, "happensAt must not be null");
        if (happensAt.isBefore(updatedAt)) {
            return false;
        }
        this.status = AiScoreStatus.PENDING;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Marks the evaluation as one that produced no score, ignoring it when it is not newer.
     *
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean markNotEvaluated(final Instant happensAt) {
        Objects.requireNonNull(happensAt, "happensAt must not be null");
        if (happensAt.isBefore(updatedAt)) {
            return false;
        }
        this.status = AiScoreStatus.NOT_EVALUATED;
        this.updatedAt = happensAt;
        return true;
    }

    /**
     * Applies an issued or corrected score, ignoring it when it is not newer than the stored one.
     *
     * @param newScore tutor usage score.
     * @param newStatus lifecycle status carried by the signal.
     * @param happensAt moment the signal was produced.
     * @return true when the signal was accepted.
     */
    public boolean applyScore(final int newScore, final AiScoreStatus newStatus, final Instant happensAt) {
        Objects.requireNonNull(newStatus, "newStatus must not be null");
        Objects.requireNonNull(happensAt, "happensAt must not be null");
        if (newStatus != AiScoreStatus.EMITTED && newStatus != AiScoreStatus.MODIFIED) {
            throw new IllegalArgumentException("a scored evaluation must be emitted or corrected");
        }
        if (happensAt.isBefore(updatedAt)) {
            return false;
        }
        this.status = newStatus;
        this.score = newScore;
        this.issuedAt = happensAt;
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
     * Gets the attempt identifier.
     *
     * @return attempt identifier.
     */
    public String getAttemptId() {
        return attemptId;
    }

    /**
     * Gets the tutor usage score.
     *
     * @return score or null while pending or not evaluated.
     */
    public Integer getScore() {
        return score;
    }

    /**
     * Gets the lifecycle status.
     *
     * @return status.
     */
    public AiScoreStatus getStatus() {
        return status;
    }

    /**
     * Gets the issue moment.
     *
     * @return issue moment, or null when there is no score.
     */
    public Instant getIssuedAt() {
        return issuedAt;
    }

    /**
     * Gets the reception of the last accepted signal.
     *
     * @return last update instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
