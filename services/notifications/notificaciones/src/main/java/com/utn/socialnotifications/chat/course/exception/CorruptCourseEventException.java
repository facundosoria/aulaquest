package com.utn.socialnotifications.chat.course.exception;

/**
 * Raised when a courses.lifecycle event cannot be projected because its contract is broken.
 *
 * <p>It is deliberately not swallowed: the listener lets it escape so the poller's error handler
 * routes the record to the {@code courses.events.DLT} dead letter topic after its retries, instead
 * of a corrupt record blocking the partition.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class CorruptCourseEventException extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what part of the contract was broken.
     */
    public CorruptCourseEventException(final String message) {
        super(message);
    }

    /**
     * Creates the exception keeping the cause that made the payload unreadable.
     *
     * @param message what part of the contract was broken.
     * @param cause parser failure that proved it.
     */
    public CorruptCourseEventException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
