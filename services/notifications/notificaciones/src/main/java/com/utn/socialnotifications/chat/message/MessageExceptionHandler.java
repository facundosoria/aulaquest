package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.controller.ChatController;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejectedException;
import com.utn.socialnotifications.chat.request.MessageRequestController;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * HTTP mapping for the send path: the common contract plus the legacy {@code reason}, built by
 * {@link SendRefusalProblems} so the STOMP path answers the same. It does not touch the 409 of the
 * room endpoints.
 */
@RestControllerAdvice(assignableTypes = {MessageController.class, ChatController.class,
        MessageRequestController.class})
@Order(AdviceOrder.MESSAGES)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class MessageExceptionHandler {

    /** Logger for integrity violations that are not the duplicate client id. */
    private static final Logger LOG = LoggerFactory.getLogger(MessageExceptionHandler.class);

    /** Unique index behind the idempotency of a retried send. */
    private static final String CLIENT_ID_CONSTRAINT = "uk_chat_message_client_id";

    /**
     * A rule refused the sender. A closed room is 422, every other refusal is 403.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(SendDeniedException.class)
    public ResponseEntity<ProblemDetail> denied(final SendDeniedException exception,
                                                final HttpServletRequest request) {
        return respond(SendRefusalProblems.denied(exception).build(request));
    }

    /**
     * The text filter refused the content.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(ContentRejectedException.class)
    public ResponseEntity<ProblemDetail> rejected(final ContentRejectedException exception,
                                                  final HttpServletRequest request) {
        return respond(SendRefusalProblems.rejected(exception).build(request));
    }

    /**
     * A reply that cannot be sent.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(ReplyRejectedException.class)
    public ResponseEntity<ProblemDetail> reply(final ReplyRejectedException exception,
                                               final HttpServletRequest request) {
        return respond(SendRefusalProblems.reply(exception).build(request));
    }

    /**
     * The sender is over the rate limit.
     *
     * @param exception refusal.
     * @param request current request.
     * @return 429 with the seconds to wait in params and in {@code Retry-After}.
     */
    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<ProblemDetail> rateLimited(final RateLimitedException exception,
                                                     final HttpServletRequest request) {
        ProblemDetail problem = SendRefusalProblems.rateLimited(exception).build(request);
        return ResponseEntity.status(problem.getStatus())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfterSeconds()))
                .body(problem);
    }

    /**
     * Two sends with the same client identifier ran at the same time and the other one stored first. The
     * first answer is already there, so the client retries and gets it. Any other violation is a bug and
     * is not hidden as a conflict: it is logged and answered as 500 {@code INTERNAL_ERROR}.
     *
     * @param exception the violation.
     * @param request current request.
     * @return 409 with the code, or 500 for any other constraint.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> duplicate(final DataIntegrityViolationException exception,
                                                   final HttpServletRequest request) {
        if (!String.valueOf(exception.getMostSpecificCause().getMessage()).contains(CLIENT_ID_CONSTRAINT)) {
            // Rethrowing from an advice skips the other advices and ends in Boot's /error page, so the
            // bug is logged and answered here as INTERNAL_ERROR, without database details.
            LOG.error("Unexpected integrity violation on the send path", exception);
            return respond(Problems.of(NotificationsErrorCode.INTERNAL_ERROR)
                    .detail("An unexpected error occurred.")
                    .build(request));
        }
        return respond(Problems.of(HttpStatus.CONFLICT, NotificationsErrorCode.NOTIFICATIONS_CHAT_SEND_IN_PROGRESS)
                .detail("The same message is already being sent; retry to get its result.")
                .legacy(SendRefusalProblems.REASON, "ALREADY_IN_PROGRESS")
                .build(request));
    }

    /**
     * Moderation blocked the text.
     *
     * @param exception refusal.
     * @param request current request.
     * @return 422 with the code, the message id in params and the legacy {@code message_id}.
     */
    @ExceptionHandler(MessageBlockedException.class)
    public ResponseEntity<ProblemDetail> blocked(final MessageBlockedException exception,
                                                 final HttpServletRequest request) {
        return respond(SendRefusalProblems.blocked(exception).build(request));
    }

    private static ResponseEntity<ProblemDetail> respond(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }
}
