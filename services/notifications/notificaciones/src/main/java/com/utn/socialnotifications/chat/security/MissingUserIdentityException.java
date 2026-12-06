package com.utn.socialnotifications.chat.security;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The caller identity header is missing or not a UUID. 401.
 */
public final class MissingUserIdentityException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param message human sentence, without identifiers.
     */
    public MissingUserIdentityException(final String message) {
        this(message, null);
    }

    /**
     * Creates the refusal with its cause.
     *
     * @param message human sentence, without identifiers.
     * @param cause parsing failure.
     */
    public MissingUserIdentityException(final String message, final Throwable cause) {
        super(HttpStatus.UNAUTHORIZED, NotificationsErrorCode.UNAUTHENTICATED, message, cause);
    }
}
