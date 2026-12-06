package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

/** Reads the state of a course cohort from the course service (T02). */
@SuppressWarnings("PMD.CommentSize")
public interface CourseCohortPort {

    /**
     * Tells whether the cohort is closed, that is archived or no longer available. When the state
     * cannot be confirmed it throws {@code CourseCohortUnavailableException}.
     * @param courseCohortId the cohort retained by the attempt
     * @return {@code true} when the cohort is archived or the course service does not know it
     */
    boolean isClosed(String courseCohortId);
}
