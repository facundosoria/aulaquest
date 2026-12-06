package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Refusals of the message requests as RFC 9457 problems. The send path's own refusals (blocked,
 * rate limited, invalid text) are answered by the message advice, which runs first.
 */
@RestControllerAdvice(assignableTypes = MessageRequestController.class)
@Order(AdviceOrder.DIRECTORY)
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class MessageRequestExceptionHandler {

    /**
     * A refusal of the requests.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(ChatException.class)
    public ResponseEntity<ProblemDetail> refused(final ChatException exception, final HttpServletRequest request) {
        return ChatProblems.respond(exception, ChatProblems.errorName(exception.status()), request);
    }
}
