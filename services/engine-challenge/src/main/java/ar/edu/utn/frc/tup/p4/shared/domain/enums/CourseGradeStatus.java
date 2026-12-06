package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Outcome of a student in a whole course, derived from the challenges that count for its final score.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CourseGradeStatus {
    /** Every counted challenge is resolved and the final score reached the course threshold. */
    APPROVED,
    /** Every counted challenge is resolved and the final score stayed below the course threshold. */
    FAILED,
    /** At least one counted challenge is open, pending correction, or has attempts left. */
    IN_PROGRESS,
    /** The student holds no attempt in the course. */
    NOT_STARTED
}
