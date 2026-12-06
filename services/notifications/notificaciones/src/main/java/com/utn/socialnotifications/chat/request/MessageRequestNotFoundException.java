package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * No request with that id addressed to the caller. Somebody else's request answers the same, so
 * nobody learns it exists. Answered 404 {@code NOTIFICATIONS_CHAT_REQUEST_NOT_FOUND}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class MessageRequestNotFoundException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "No such message request.";

    /**
     * Creates the refusal.
     */
    public MessageRequestNotFoundException() {
        super(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_NOT_FOUND, MESSAGE, null);
    }
}
