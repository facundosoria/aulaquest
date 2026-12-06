package com.utn.socialnotifications.chat.web;

import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A chat or appeal request with a missing or invalid field. Answered 400 {@code VALIDATION_ERROR}
 * with one {@code errors[]} entry naming the field as it travels on the wire.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InvalidChatRequestException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param field field name on the wire (snake_case for body fields).
     * @param fieldCode field code ({@code VALIDATION_REQUIRED}, {@code VALIDATION_TOO_LONG}...).
     * @param fieldParams min, max or allowed, may be {@code null}.
     * @param message human sentence.
     */
    public InvalidChatRequestException(final String field, final NotificationsErrorCode fieldCode,
                                       final Map<String, Object> fieldParams, final String message) {
        super(HttpStatus.BAD_REQUEST, NotificationsErrorCode.VALIDATION_ERROR, message, null);
        fieldError(FieldErrors.entry(field, fieldCode, fieldParams));
    }

    /**
     * A required field that is missing.
     *
     * @param field field name on the wire.
     * @return the refusal.
     */
    public static InvalidChatRequestException required(final String field) {
        return new InvalidChatRequestException(field, NotificationsErrorCode.VALIDATION_REQUIRED, null,
                "Field '" + field + "' is required.");
    }

    /**
     * A field whose value is not accepted.
     *
     * @param field field name on the wire.
     * @return the refusal.
     */
    public static InvalidChatRequestException invalid(final String field) {
        return new InvalidChatRequestException(field, NotificationsErrorCode.VALIDATION_INVALID_VALUE, null,
                "Field '" + field + "' has an invalid value.");
    }
}
