package com.utn.socialnotifications.chat.retention.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a retention batch is not found by ID (HU 5/5 - T02).
 *
 * <p>Responds with 404 Not Found.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class RetentionBatchNotFoundException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the refusal for an unknown retention batch.
     *
     * @param batchId retention batch identifier.
     */
    public RetentionBatchNotFoundException(final UUID batchId) {
        super(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOT_FOUND,
                "Retention batch not found: " + batchId, null);
        param("batchId", batchId);
    }
}
