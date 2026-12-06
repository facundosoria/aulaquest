package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * The frozen submission does not fit in the archive the reviewer mode accepts.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewArchiveTooLargeException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the refusal with the fixed public message. */
    public ReviewArchiveTooLargeException() {
        super("The frozen submission is too large to review in the desktop app.");
    }
}
