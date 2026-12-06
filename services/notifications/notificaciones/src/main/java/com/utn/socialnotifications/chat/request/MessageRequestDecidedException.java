package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The recipient tried to decline a request they already accepted. Answered 409
 * {@code NOTIFICATIONS_CHAT_REQUEST_ALREADY_DECIDED}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class MessageRequestDecidedException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "The message request was already accepted.";

    /**
     * Creates the refusal.
     */
    public MessageRequestDecidedException() {
        super(HttpStatus.CONFLICT, NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_ALREADY_DECIDED, MESSAGE, null);
    }
}
