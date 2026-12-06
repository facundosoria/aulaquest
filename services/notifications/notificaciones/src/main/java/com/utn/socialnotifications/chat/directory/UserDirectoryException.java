package com.utn.socialnotifications.chat.directory;

/**
 * Raised when the Users directory cannot serve a request for a reason other than "not found".
 *
 * <p>It carries the HTTP status to answer the caller with and a stable reason code. A {@code 403}
 * means the service is missing its scope (a configuration fault, not a user error); {@code 400} is a
 * rejected term; {@code 429} is the upstream rate limit; {@code 502}/{@code 503} is Users
 * unavailable or answering something unexpected.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class UserDirectoryException extends RuntimeException {

    /** Serial version. */
    private static final long serialVersionUID = 1L;

    /** Status to answer the caller with. */
    private final int statusCode;

    /** Stable reason code. */
    private final String reasonCode;

    /**
     * Creates the exception.
     *
     * @param httpStatus status to answer the caller with.
     * @param reason stable reason code.
     */
    public UserDirectoryException(final int httpStatus, final String reason) {
        this(httpStatus, reason, null);
    }

    /**
     * Creates the exception with the upstream cause.
     *
     * @param httpStatus status to answer the caller with.
     * @param reason stable reason code.
     * @param cause upstream failure.
     */
    public UserDirectoryException(final int httpStatus, final String reason, final Throwable cause) {
        super(reason, cause);
        this.statusCode = httpStatus;
        this.reasonCode = reason;
    }

    /**
     * Returns the status to answer the caller with.
     *
     * @return HTTP status code.
     */
    public int status() {
        return statusCode;
    }

    /**
     * Returns the stable reason code.
     *
     * @return reason code.
     */
    public String reason() {
        return reasonCode;
    }
}
