package com.utn.socialnotifications.chat.teacher.broadcast;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Thrown when the broadcast message content is blocked by moderation upfront before sending (L5).
 */
@ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
@SuppressWarnings("PMD.CommentSize")
public class BroadcastModerationRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message rejection detail.
     */
    public BroadcastModerationRejectedException(final String message) {
        super(message);
    }
}
