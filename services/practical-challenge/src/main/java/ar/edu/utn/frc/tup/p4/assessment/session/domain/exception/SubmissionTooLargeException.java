package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the tree of the head to submit exceeds the bounds of what can be handed
 * to the Sandbox. Nothing was frozen, so the student can reduce the delivery and submit again.
 */
@SuppressWarnings("PMD.CommentSize")
public class SubmissionTooLargeException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SubmissionTooLargeException() {
        super("The delivery is too large to be submitted");
    }
}
