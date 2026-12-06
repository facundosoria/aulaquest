package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

/**
 * Non-retryable contract failure of the LLM hop: a 4xx other than timeout or
 * rate limit, or a response without the durable request id.
 */
public class AuthoringLlmContractException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the failure.
     * @param message safe message
     */
    public AuthoringLlmContractException(String message) {
        super(message);
    }

    /**
     * Creates the failure with its cause.
     * @param message safe message
     * @param cause underlying failure
     */
    public AuthoringLlmContractException(String message, Throwable cause) {
        super(message, cause);
    }
}
