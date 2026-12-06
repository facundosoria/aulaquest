package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One transition of the wellbeing state, with the score that produced it.
 *
 * <p>Every change is recorded, even the ones the weekly cap suppressed: the history is the audit of
 * the emotional state, while the notification is just a courtesy.</p>
 */
@Entity
@Table(name = "wellbeing_state_changes")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingStateChange {

    /** Length of the state columns. */
    private static final int STATE_LENGTH = 10;

    /** Sequence-backed row identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    /** Student identifier. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** State before the change; null on the first calculation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "previous_state", length = STATE_LENGTH)
    private WellbeingState previousState;

    /** State after the change. */
    @Enumerated(EnumType.STRING)
    @Column(name = "new_state", nullable = false, length = STATE_LENGTH)
    private WellbeingState newState;

    /** Score that produced the transition. */
    @Column(name = "score", nullable = false)
    private int score;

    /** Moment of the transition. */
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** Event id of the in-process bell notification; reusing it makes retries idempotent. */
    @Column(name = "notification_event_id", nullable = false, updatable = false)
    private UUID notificationEventId;

    /** True once the change was announced to the student. */
    @Column(name = "notified", nullable = false)
    private boolean notified;

    /**
     * Required by JPA.
     */
    protected WellbeingStateChange() {
        // Required by JPA.
    }

    /**
     * Records a transition.
     *
     * @param changeStudentId student identifier.
     * @param changeCourseId course identifier.
     * @param from state before the change; null on the first calculation.
     * @param to state after the change.
     * @param transitionScore score that produced the transition.
     * @param happenedAt moment of the transition.
     */
    public WellbeingStateChange(final UUID changeStudentId, final UUID changeCourseId,
                                final WellbeingState from, final WellbeingState to,
                                final int transitionScore, final Instant happenedAt) {
        this.studentId = Objects.requireNonNull(changeStudentId, "changeStudentId must not be null");
        this.courseId = Objects.requireNonNull(changeCourseId, "changeCourseId must not be null");
        this.previousState = from;
        this.newState = Objects.requireNonNull(to, "to must not be null");
        this.score = transitionScore;
        this.occurredAt = Objects.requireNonNull(happenedAt, "happenedAt must not be null");
        this.notificationEventId = UUID.randomUUID();
        this.notified = false;
    }

    /**
     * Marks the change as announced.
     */
    public void markNotified() {
        this.notified = true;
    }

    /**
     * Gets the row identifier.
     *
     * @return identifier.
     */
    public Long getId() {
        return id;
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
     * Gets the previous state.
     *
     * @return previous state or null on the first calculation.
     */
    public WellbeingState getPreviousState() {
        return previousState;
    }

    /**
     * Gets the new state.
     *
     * @return new state.
     */
    public WellbeingState getNewState() {
        return newState;
    }

    /**
     * Gets the score of the transition.
     *
     * @return score.
     */
    public int getScore() {
        return score;
    }

    /**
     * Gets the transition moment.
     *
     * @return transition instant.
     */
    public Instant getOccurredAt() {
        return occurredAt;
    }

    /**
     * Gets the event id used by the bell notification.
     *
     * @return notification event identifier.
     */
    public UUID getNotificationEventId() {
        return notificationEventId;
    }

    /**
     * Returns whether the change was announced.
     *
     * @return true when the student was notified.
     */
    public boolean isNotified() {
        return notified;
    }
}
