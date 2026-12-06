package com.utn.socialnotifications.chat.retention.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an extension request lacks a non-empty reason (HU 5/5 - T02, BR-02).
 *
 * <p>Responds with 422 Unprocessable Entity.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class RetentionReasonRequiredException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the refusal for missing reason.
     */
    public RetentionReasonRequiredException() {
        super(HttpStatus.UNPROCESSABLE_ENTITY, NotificationsErrorCode.VALIDATION_REQUIRED,
                "Extension requires a non-empty reason (BR-02)", null);
        fieldError(FieldErrors.entry("reason", NotificationsErrorCode.VALIDATION_REQUIRED));
    }
}
