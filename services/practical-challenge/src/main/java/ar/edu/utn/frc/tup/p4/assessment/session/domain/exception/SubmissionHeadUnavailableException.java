package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the submit route cannot resolve a head to freeze: the delivery branch of
 * the attempt has no commit. Nothing was frozen, so the student can push and submit again.
 */
@SuppressWarnings("PMD.CommentSize")
public class SubmissionHeadUnavailableException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public SubmissionHeadUnavailableException() {
        super("The delivery branch of the attempt has no commit to submit");
    }
}
