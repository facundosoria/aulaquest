package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when an attempt-creation request cannot yield a course cohort: it has
 * no {@code course_cohort_id} and its {@code course_id} is missing or not a
 * UUID. A new attempt without a cohort would be unusable by the Git proxy, the
 * tutor and the LLM paths, so it is rejected before any side effect.
 */
public class InvalidAttemptCohortException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the standard message.
     */
    public InvalidAttemptCohortException() {
        super("course_cohort_id is required unless course_id is present and a UUID");
    }
}
