package com.utn.socialnotifications.chat.retention.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an extension request provides a non-future expiration date (HU 5/5 - T02).
 *
 * <p>Responds with 400 Bad Request.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class InvalidRetentionDateException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the refusal for past or missing expiration date.
     *
     * @param message descriptive message.
     */
    public InvalidRetentionDateException(final String message) {
        super(HttpStatus.BAD_REQUEST, NotificationsErrorCode.VALIDATION_INVALID_VALUE, message, null);
        fieldError(FieldErrors.entry("new_retention_until", NotificationsErrorCode.VALIDATION_OUT_OF_RANGE));
    }
}
