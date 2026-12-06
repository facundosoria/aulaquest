package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

/**
 * A static analysis could not give an answer: the solution is over the limits or the parser failed in a
 * way that must not be scored as zero. The caller decides whether the result is pending or unavailable.
 */
@SuppressWarnings("PMD.CommentSize")
public class StaticAnalysisUnavailableException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param reason why the analysis has no answer, fit to be shown to the author
     */
    public StaticAnalysisUnavailableException(String reason) {
        super(reason);
    }

    /**
     * Creates the exception with a cause.
     * @param reason why the analysis has no answer
     * @param cause the failure
     */
    public StaticAnalysisUnavailableException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
