package com.utn.socialnotifications.chat.incident.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a user attempts to report their own chat message (HU 5/3 - T03, BR-01).
 */
@SuppressWarnings("PMD.CommentSize")
public final class CannotReportOwnMessageException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception.
     *
     * @param message descriptive refusal message.
     */
    public CannotReportOwnMessageException(final String message) {
        super(HttpStatus.BAD_REQUEST, NotificationsErrorCode.BAD_REQUEST, message, null);
    }
}
