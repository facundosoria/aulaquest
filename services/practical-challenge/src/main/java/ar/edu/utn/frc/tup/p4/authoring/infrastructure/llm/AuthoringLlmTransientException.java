package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import java.time.Duration;

/**
 * Retryable failure of the LLM hop: timeout, transport, 429 or 5xx. It never
 * changes the terminal state of an operation on its own.
 */
public class AuthoringLlmTransientException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Delay requested by a {@code Retry-After} header, or null. */
    private final Duration retryAfter;

    /**
     * Creates the failure.
     * @param message safe message
     * @param requestedDelay requested delay, or null
     */
    public AuthoringLlmTransientException(String message, Duration requestedDelay) {
        super(message);
        this.retryAfter = requestedDelay;
    }

    /**
     * Creates the failure with its cause.
     * @param message safe message
     * @param requestedDelay requested delay, or null
     * @param cause underlying failure
     */
    public AuthoringLlmTransientException(String message, Duration requestedDelay, Throwable cause) {
        super(message, cause);
        this.retryAfter = requestedDelay;
    }

    /**
     * Returns the delay requested by the peer.
     * @return the delay, or null
     */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
