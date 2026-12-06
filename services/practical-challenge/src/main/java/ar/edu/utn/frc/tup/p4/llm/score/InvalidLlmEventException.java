package ar.edu.utn.frc.tup.p4.llm.score;

/** Raised for an invalid score event that must not affect an attempt. */
public class InvalidLlmEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** @param message safe validation reason */
    public InvalidLlmEventException(String message) {
        super(message);
    }

    /**
     * Creates a validation error that preserves its parsing cause.
     * @param message safe validation reason
     * @param cause parsing failure
     */
    public InvalidLlmEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
