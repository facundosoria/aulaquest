package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The requester asked to write again while their request is still waiting. A declined one answers
 * {@link RequestDeclinedException} instead. Answered 403 {@code NOTIFICATIONS_CHAT_REQUEST_PENDING}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RequestPendingException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "The message request is still waiting for the recipient.";

    /**
     * Creates the refusal.
     */
    public RequestPendingException() {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_PENDING, MESSAGE, null);
    }

    /**
     * Creates the refusal after a race on the room, keeping what failed.
     *
     * @param cause the failure that showed the other request won.
     */
    public RequestPendingException(final Throwable cause) {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_PENDING, MESSAGE, cause);
    }
}
