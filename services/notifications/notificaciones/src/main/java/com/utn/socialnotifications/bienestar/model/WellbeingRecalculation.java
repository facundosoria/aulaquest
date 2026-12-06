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
 * Deferred recalculation of one student and course.
 *
 * <p>A burst of events leaves a single row with the same due moment instead of one job per event:
 * when the row exists, a new signal only extends the due moment, never duplicates work. The
 * dispatcher picks the rows that are due and deletes them, so restarts and multiple replicas are
 * safe.</p>
 */
@Entity
@Table(name = "wellbeing_recalculations")
@IdClass(WellbeingRecalculationId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRecalculation {

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Moment from which the pair is ready to be recalculated. */
    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    /** Moment the pair was first marked dirty. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Required by JPA.
     */
    protected WellbeingRecalculation() {
        // Required by JPA.
    }

    /**
     * Requests a deferred recalculation.
     *
     * @param pendingStudentId student identifier.
     * @param pendingCourseId course identifier.
     * @param readyAt moment from which the pair may be recalculated.
     * @param requestedAt moment the request was created.
     */
    public WellbeingRecalculation(final UUID pendingStudentId, final UUID pendingCourseId,
                                  final Instant readyAt, final Instant requestedAt) {
        this.studentId = Objects.requireNonNull(pendingStudentId, "pendingStudentId must not be null");
        this.courseId = Objects.requireNonNull(pendingCourseId, "pendingCourseId must not be null");
        this.dueAt = Objects.requireNonNull(readyAt, "readyAt must not be null");
        this.createdAt = Objects.requireNonNull(requestedAt, "requestedAt must not be null");
    }

    /**
     * Extends the due moment, grouping one more event into the same recalculation.
     *
     * @param readyAt new due moment.
     */
    public void reschedule(final Instant readyAt) {
        this.dueAt = Objects.requireNonNull(readyAt, "readyAt must not be null");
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
     * Gets the due moment.
     *
     * @return moment from which the pair is ready.
     */
    public Instant getDueAt() {
        return dueAt;
    }

    /**
     * Gets the creation moment.
     *
     * @return moment the request was created.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
