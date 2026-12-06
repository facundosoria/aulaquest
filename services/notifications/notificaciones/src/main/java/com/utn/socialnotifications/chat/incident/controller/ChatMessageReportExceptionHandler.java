package com.utn.socialnotifications.chat.incident.controller;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.ErrorTypes;
import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Exception handler advice dedicated to message reporting endpoints.
 */
@RestControllerAdvice(assignableTypes = {
        ChatMessageReportController.class
})
@Order(AdviceOrder.MESSAGES)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class ChatMessageReportExceptionHandler {

    /** Legacy error property name. */
    private static final String ERROR = "error";

    /** Legacy message property name. */
    private static final String MESSAGE = "message";

    /**
     * Handles domain chat refusals (such as own message, not channel member, not found, unauthenticated).
     *
     * @param exception refusal.
     * @param request current request.
     * @return ProblemDetail response.
     */
    @ExceptionHandler(ChatException.class)
    public ResponseEntity<ProblemDetail> refusal(final ChatException exception, final HttpServletRequest request) {
        return ResponseEntity.status(exception.status()).body(ChatProblems.problem(exception)
                .legacy(ERROR, ChatProblems.errorName(exception.status()))
                .legacy(MESSAGE, exception.getMessage())
                .build(request));
    }

    /**
     * Handles rate limit violations when reporting messages.
     *
     * @param exception rate limit exception.
     * @param request current request.
     * @return 429 Too Many Requests with Retry-After header.
     */
    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<ProblemDetail> rateLimited(final RateLimitedException exception,
                                                     final HttpServletRequest request) {
        final ProblemDetail problem = Problems.of(HttpStatus.TOO_MANY_REQUESTS,
                        NotificationsErrorCode.NOTIFICATIONS_CHAT_RATE_LIMITED)
                .detail("Rate limit exceeded for message reports. Please try again later.")
                .params(java.util.Map.of("retryAfter", exception.retryAfterSeconds()))
                .legacy(ERROR, HttpStatus.TOO_MANY_REQUESTS.name())
                .legacy(MESSAGE, "Rate limit exceeded.")
                .build(request);

        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfterSeconds()))
                .body(problem);
    }

    /**
     * Handles validation errors for request payloads.
     *
     * @param exception validation failure.
     * @param request current request.
     * @return 400 Bad Request with field errors.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> validation(final MethodArgumentNotValidException exception,
                                                    final HttpServletRequest request) {
        return ResponseEntity.badRequest().body(Problems.of(NotificationsErrorCode.VALIDATION_ERROR)
                .type(ErrorTypes.VALIDATION)
                .title("Invalid request")
                .detail("The request has invalid fields.")
                .errors(FieldErrors.from(exception.getBindingResult().getFieldErrors(), true))
                .legacy(ERROR, HttpStatus.BAD_REQUEST.name())
                .legacy(MESSAGE, "Validation failed.")
                .build(request));
    }
}
