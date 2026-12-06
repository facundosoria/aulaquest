package ar.edu.utn.frc.tup.p4.criteria.tool.pmd;

/**
 * PMD could not give an answer: the solution is over the limits, the analysis timed out, or the
 * tool failed. The criterion that asked for it becomes pending; it is never scored zero.
 */
@SuppressWarnings("PMD.CommentSize")
public class PmdUnavailableException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param reason why PMD has no answer, in Spanish, fit to be shown to the author
     */
    public PmdUnavailableException(String reason) {
        super(reason);
    }

    /**
     * Creates the exception with a cause.
     * @param reason why PMD has no answer, in Spanish
     * @param cause the failure
     */
    public PmdUnavailableException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
