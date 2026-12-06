package com.utn.socialnotifications.bienestar.exception;

/**
 * Raised when an event cannot be understood as the bus contract requires.
 *
 * <p>The record is not swallowed: the exception escapes the listener, the poller retries and the
 * message ends up in the topic dead letter, which is this service's error queue.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class CorruptWellbeingEventException extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param reason what is missing or malformed.
     */
    public CorruptWellbeingEventException(final String reason) {
        super("Corrupt wellbeing event: " + reason);
    }

    /**
     * Creates the exception with its original cause.
     *
     * @param reason what is missing or malformed.
     * @param cause original failure.
     */
    public CorruptWellbeingEventException(final String reason, final Throwable cause) {
        super("Corrupt wellbeing event: " + reason, cause);
    }
}
