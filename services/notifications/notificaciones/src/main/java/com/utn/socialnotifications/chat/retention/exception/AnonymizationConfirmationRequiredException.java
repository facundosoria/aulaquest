package com.utn.socialnotifications.chat.retention.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an anonymization request lacks explicit confirmation matching the batch ID (HU 5/5 - T03, BR-01).
 *
 * <p>Responds with 422 Unprocessable Entity.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class AnonymizationConfirmationRequiredException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the refusal for missing or invalid confirmation.
     *
     * @param batchId target batch identifier.
     */
    public AnonymizationConfirmationRequiredException(final UUID batchId) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, NotificationsErrorCode.VALIDATION_REQUIRED,
                "Anonymization requires explicit confirmation matching batchId '" + batchId + "' (BR-01)", null);
        fieldError(FieldErrors.entry("confirmation", NotificationsErrorCode.VALIDATION_REQUIRED));
        param("batchId", batchId);
    }
}
