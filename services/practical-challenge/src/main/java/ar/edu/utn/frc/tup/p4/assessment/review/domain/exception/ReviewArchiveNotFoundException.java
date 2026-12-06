package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

/**
 * The review session has no archive: the package was never built, so the token is valid but there is
 * nothing to download. It is not a token failure, so the desktop must not re-exchange the code.
 */
@SuppressWarnings("PMD.CommentSize")
public class ReviewArchiveNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the refusal with the fixed public message. */
    public ReviewArchiveNotFoundException() {
        super("This review session has no archive.");
    }
}
