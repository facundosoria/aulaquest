package com.utn.socialnotifications.chat.retention.exception;

import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when attempting to resolve a retention batch that is not in PENDIENTE_DE_DECISION (HU 5/5 - T02, BR-01).
 *
 * <p>Responds with 409 Conflict.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class RetentionBatchAlreadyResolvedException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the refusal for an already resolved or non-pending batch.
     *
     * @param batchId retention batch identifier.
     * @param currentState current lifecycle state.
     */
    public RetentionBatchAlreadyResolvedException(final UUID batchId, final RetentionStatus currentState) {
        super(HttpStatus.CONFLICT, NotificationsErrorCode.CONFLICT,
                "Retention batch " + batchId + " is not in PENDIENTE_DE_DECISION state (current: "
                        + (currentState != null ? currentState.name() : "UNKNOWN") + ") (BR-01)", null);
        param("batchId", batchId);
        param("currentState", currentState != null ? currentState.name() : "UNKNOWN");
    }
}
