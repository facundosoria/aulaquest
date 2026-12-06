package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * No chat message with that id. 404.
 */
public final class MessageNotFoundException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param message human sentence, without identifiers.
     */
    public MessageNotFoundException(final String message) {
        super(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOTIFICATIONS_CHAT_MESSAGE_NOT_FOUND, message, null);
    }

    /**
     * Creates the refusal for an id.
     *
     * @param messageId missing message.
     * @return the refusal.
     */
    public static MessageNotFoundException of(final UUID messageId) {
        MessageNotFoundException exception = new MessageNotFoundException("Message not found.");
        exception.param("messageId", messageId);
        return exception;
    }
}
