package com.utn.socialnotifications.chat.incident.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a user attempts to report a message from a channel they do not belong to (HU 5/3 - T03, BR-01).
 */
@SuppressWarnings("PMD.CommentSize")
public final class NotChannelMemberException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception.
     *
     * @param message descriptive refusal message.
     */
    public NotChannelMemberException(final String message) {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED, message, null);
    }
}
