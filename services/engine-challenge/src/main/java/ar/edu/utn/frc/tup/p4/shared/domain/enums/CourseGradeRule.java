package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Aggregation rule that turns the counted score of every challenge of a course into the final score.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CourseGradeRule {
    /** Averages only the challenges the course marks as mandatory. */
    AVERAGE_MANDATORY,
    /** Averages every challenge of the course, mandatory or not. */
    AVERAGE_ALL
}
