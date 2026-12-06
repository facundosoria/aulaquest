package com.utn.socialnotifications.chat.message;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Display text used by a feature (a poll option, for example) was blocked or could not be evaluated.
 */
@ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
@SuppressWarnings("PMD.CommentSize")
public class ContentModerationRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param message human detail.
     */
    public ContentModerationRejectedException(final String message) {
        super(message);
    }
}
