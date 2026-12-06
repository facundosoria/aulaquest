package com.utn.socialnotifications.chat.directory;

/**
 * Raised when a Users directory lookup does not find the account (unknown or deleted id).
 */
@SuppressWarnings("PMD.CommentSize")
public class UserNotFoundException extends RuntimeException {

    /** Serial version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     */
    public UserNotFoundException() {
        super("user not found");
    }

    /**
     * Creates the exception with the upstream cause.
     *
     * @param cause upstream failure.
     */
    public UserNotFoundException(final Throwable cause) {
        super("user not found", cause);
    }
}
