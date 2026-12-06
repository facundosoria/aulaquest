package ar.edu.utn.frc.tup.p4.exceptions;

/** Rejection of an invalid or conflicting execution composition in a practical challenge request. */
@SuppressWarnings("PMD.CommentSize")
public class CompositionException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /** Stable code exposed to HTTP clients. */
    private final PracticalErrorCode errorCode;

    /**
     * Creates a composition rejection.
     * @param initialCode stable code of the rejection
     * @param message actionable explanation of the rejection
     */
    public CompositionException(PracticalErrorCode initialCode, String message) {
        super(message);
        this.errorCode = initialCode;
    }

    /**
     * Returns the stable error code.
     * @return the error code
     */
    public PracticalErrorCode code() {
        return errorCode;
    }
}
