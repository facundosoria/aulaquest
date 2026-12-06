package com.utn.socialnotifications.notifications.terms;

/**
 * The active user directory of tpi-users could not be read. The terms event is not acknowledged, so the
 * Kafka consumer retries it.
 */
@SuppressWarnings("PMD.CommentSize")
public class ActiveUserDirectoryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what failed.
     */
    public ActiveUserDirectoryException(final String message) {
        super(message);
    }

    /**
     * Creates the exception with its cause.
     *
     * @param message what failed.
     * @param cause underlying error.
     */
    public ActiveUserDirectoryException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
