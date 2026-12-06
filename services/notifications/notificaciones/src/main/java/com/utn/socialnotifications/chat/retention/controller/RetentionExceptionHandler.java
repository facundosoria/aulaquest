package com.utn.socialnotifications.chat.retention.controller;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Controller advice handling exceptions for chat retention endpoints (HU 5/5).
 */
@RestControllerAdvice(basePackages = "com.utn.socialnotifications.chat.retention")
@Order(AdviceOrder.RETENTION)
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionExceptionHandler {

    /** Legacy error property name. */
    private static final String ERROR = "error";

    /** Legacy message property name. */
    private static final String MESSAGE = "message";

    /**
     * Handles domain chat retention exceptions and refusals (400, 401, 404, 409, 422).
     *
     * @param exception retention domain refusal.
     * @param request current HTTP request.
     * @return RFC-9457 problem detail with legacy error contract fields.
     */
    @ExceptionHandler(ChatException.class)
    public ResponseEntity<ProblemDetail> refusal(final ChatException exception, final HttpServletRequest request) {
        return ResponseEntity.status(exception.status()).body(ChatProblems.problem(exception)
                .legacy(ERROR, ChatProblems.errorName(exception.status()))
                .legacy(MESSAGE, exception.getMessage())
                .build(request));
    }

    /**
     * Handles access denied exceptions for non-admin callers (403 Forbidden).
     *
     * @param request current HTTP request.
     * @return 403 Forbidden problem detail.
     */
    @ExceptionHandler(ChannelAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> forbidden(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.FORBIDDEN,
                NotificationsErrorCode.NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED, "FORBIDDEN",
                "The caller is not an administrator.", null, request);
    }

    /**
     * Handles standard Bean Validation failures on retention request bodies (400 / 422).
     *
     * @param exception validation exception.
     * @param request current HTTP request.
     * @return RFC-9457 problem detail with validation errors.
     */
    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(
            final org.springframework.web.bind.MethodArgumentNotValidException exception,
            final HttpServletRequest request) {
        final boolean hasReasonOrConfirmationError = exception.getBindingResult().getFieldErrors().stream()
                .anyMatch(fe -> "reason".equals(fe.getField()) || "confirmation".equals(fe.getField()));
        final HttpStatus status = hasReasonOrConfirmationError
                ? HttpStatus.UNPROCESSABLE_ENTITY : HttpStatus.BAD_REQUEST;
        final String errorName = status == HttpStatus.UNPROCESSABLE_ENTITY ? "UNPROCESSABLE_CONTENT" : "BAD_REQUEST";

        return ResponseEntity.status(status).body(Problems.of(status, NotificationsErrorCode.VALIDATION_ERROR)
                .detail("The request has invalid fields.")
                .legacy(ERROR, errorName)
                .legacy(MESSAGE, "The request has invalid fields.")
                .build(request));
    }
}
