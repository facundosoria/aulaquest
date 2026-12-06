package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The requester asked to write again before the decline cooldown ended. Answered 403
 * {@code NOTIFICATIONS_CHAT_REQUEST_DECLINED}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RequestDeclinedException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "The person declined your message request.";

    /**
     * Creates the refusal.
     */
    public RequestDeclinedException() {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_DECLINED, MESSAGE, null);
    }
}
