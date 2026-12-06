package com.utn.socialnotifications.chat.broadcast;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

/**
 * Another request with the same idempotency key is still being sent.
 *
 * <p>The campaign (or the message) of that request is already stored and its recipients are being
 * written to, so the answer is not complete yet. The caller is told to retry: once the first request
 * finishes, the retry gets its stored result instead of sending again.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class BroadcastRequestInProgressException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param cause the rejected insert, kept for the log.
     */
    public BroadcastRequestInProgressException(final DataIntegrityViolationException cause) {
        super(HttpStatus.CONFLICT, NotificationsErrorCode.NOTIFICATIONS_CHAT_SEND_IN_PROGRESS,
                "The same diffusion is already being sent; retry to get its result.", cause);
    }
}
