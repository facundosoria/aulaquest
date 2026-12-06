package com.utn.socialnotifications.chat.broadcast;

import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates what the diffusion endpoints refuse with a status of their own.
 */
@RestControllerAdvice(assignableTypes = ChatBroadcastController.class)
@Order(AdviceOrder.CONVERSATIONS)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ChatBroadcastExceptionHandler {

    /** Legacy reason of a request that is still being sent. */
    private static final String ALREADY_IN_PROGRESS = "ALREADY_IN_PROGRESS";

    /**
     * A request with the same idempotency key is still being sent.
     *
     * @param exception refusal.
     * @param request current request.
     * @return 409 with the code, so the front waits and retries instead of sending again.
     */
    @ExceptionHandler(BroadcastRequestInProgressException.class)
    public ResponseEntity<ProblemDetail> inProgress(final BroadcastRequestInProgressException exception,
                                                    final HttpServletRequest request) {
        return ChatProblems.respond(exception, ALREADY_IN_PROGRESS, request);
    }
}
