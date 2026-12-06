package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

/**
 * The peer reported that the semantic review operation itself failed for good.
 *
 * <p>The review has a deterministic identity and the peer replays the receipt of a finished
 * operation, so the same failure comes back on every later lookup. Only a receipt that belongs to
 * this review and carries the {@code FAILED} status produces it; a review that is still running or
 * a transport problem stays a plain {@link IllegalStateException}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SemanticReviewFailedException extends IllegalStateException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Bounded failure code of the peer, safe to log. */
    private final String reason;

    /**
     * Creates the exception.
     * @param failureCode bounded failure code reported by the peer, never model output
     */
    public SemanticReviewFailedException(String failureCode) {
        super("The semantic review ended in a terminal failure: " + failureCode);
        this.reason = failureCode;
    }

    /**
     * Bounded failure code of the peer.
     * @return a code made of upper case letters and underscores
     */
    public String getReason() {
        return reason;
    }
}
