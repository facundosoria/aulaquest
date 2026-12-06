package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

/**
 * The LLM service reports that a durable request expired before delivering its
 * change set.
 */
public class AuthoringLlmExpiredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the failure.
     * @param message safe message
     */
    public AuthoringLlmExpiredException(String message) {
        super(message);
    }
}
