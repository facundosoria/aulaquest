package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Progress record of a student over an activity (tabla de avance).
 */
@Entity
@Table(name = "student_activity_completion")
@Getter
@NoArgsConstructor
public class StudentActivityCompletion {

    /** Maximum allowed characters for the status column. */
    public static final int MAX_STATUS_LENGTH = 30;

    /** Precision of the score column. */
    private static final int SCORE_PRECISION = 5;

    /** Scale of the score column. */
    private static final int SCORE_SCALE = 2;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Activity whose progress is tracked. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_activity_id", nullable = false)
    private CourseActivity courseActivity;

    /** Enrollment of the student. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enrollment_id", nullable = false)
    private Enrollment enrollment;

    /** Progress status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = MAX_STATUS_LENGTH)
    private CompletionStatus status;

    /** Obtained score, when the activity is graded. */
    @Column(name = "score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal score;

    /** Moment the activity was completed. */
    @Column(name = "completion_datetime")
    private LocalDateTime completionDatetime;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this row. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this row. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates a pending progress record.
     *
     * @param activity tracked activity
     * @param studentEnrollment enrollment of the student
     * @param actor user creating the record
     */
    public StudentActivityCompletion(CourseActivity activity, Enrollment studentEnrollment, UUID actor) {
        this.courseActivity = activity;
        this.enrollment = studentEnrollment;
        this.status = CompletionStatus.PENDING;
        this.active = true;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
    }

    /**
     * Marks the activity as completed with the obtained score.
     *
     * @param obtained obtained points
     * @param completedAt completion moment
     * @param actor user completing the activity
     */
    public void markCompleted(int obtained, LocalDateTime completedAt, UUID actor) {
        this.status = CompletionStatus.COMPLETED;
        this.score = BigDecimal.valueOf(obtained);
        this.completionDatetime = completedAt;
        this.lastUpdatedDatetime = completedAt;
        this.lastUpdatedUser = actor;
    }
}
