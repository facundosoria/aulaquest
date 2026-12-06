package com.utn.socialnotifications.chat.controller;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.channel.ChannelMessageNotFoundException;
import com.utn.socialnotifications.chat.conversation.ActorMismatchException;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.eligibility.NotEligibleException;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * HTTP mapping for conversation refusals: the common contract plus the legacy {@code reason}.
 */
@RestControllerAdvice(basePackages = "com.utn.socialnotifications.chat")
@Order(AdviceOrder.CONVERSATIONS)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ConversationExceptionHandler {

    /**
     * A room the rules refuse.
     *
     * @param exception refusal.
     * @param request current request.
     * @return 409 with the code of the reason.
     */
    @ExceptionHandler(ConversationDeniedException.class)
    public ResponseEntity<ProblemDetail> denied(final ConversationDeniedException exception,
                                                final HttpServletRequest request) {
        NotificationsErrorCode code = switch (exception.reason()) {
            case SAME_ACTOR -> NotificationsErrorCode.NOTIFICATIONS_CHAT_SAME_ACTOR;
            case NOT_A_MEMBER -> NotificationsErrorCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER;
            case COURSE_INACTIVE -> NotificationsErrorCode.NOTIFICATIONS_CHAT_COURSE_INACTIVE;
            case COURSE_ARCHIVED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_COURSE_ARCHIVED;
            case NOT_ALLOWED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_CONVERSATION_NOT_ALLOWED;
        };
        return ChatProblems.respond(HttpStatus.CONFLICT, code, exception.reason().name(),
                "The rules do not allow this conversation.", null, request);
    }

    /**
     * Two students who do not share an active cohort.
     *
     * @param request current request.
     * @return 403 with the code.
     */
    @ExceptionHandler(NotEligibleException.class)
    public ResponseEntity<ProblemDetail> notEligible(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_NOT_ELIGIBLE,
                NotEligibleException.REASON, "The students do not share an active course.", null, request);
    }

    /**
     * An actor in the body that is not the authenticated caller.
     *
     * @param request current request.
     * @return 403 with the code.
     */
    @ExceptionHandler(ActorMismatchException.class)
    public ResponseEntity<ProblemDetail> actorMismatch(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_ACTOR_MISMATCH,
                ActorMismatchException.REASON, "The actor in the request is not the caller.", null, request);
    }

    /**
     * Unknown room id.
     *
     * @param request current request.
     * @return 404 with the code.
     */
    @ExceptionHandler(ConversationNotFoundException.class)
    public ResponseEntity<ProblemDetail> missing(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.NOT_FOUND,
                NotificationsErrorCode.NOTIFICATIONS_CHAT_CONVERSATION_NOT_FOUND, "NOT_FOUND",
                "The conversation does not exist.", null, request);
    }

    /**
     * The history was asked around a message that is not a line of the channel (HU3/16).
     *
     * @param request current request.
     * @return 404 with the code.
     */
    @ExceptionHandler(ChannelMessageNotFoundException.class)
    public ResponseEntity<ProblemDetail> messageMissing(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.NOT_FOUND,
                NotificationsErrorCode.NOTIFICATIONS_CHAT_MESSAGE_NOT_FOUND, "NOT_FOUND",
                "The message is not part of the channel.", null, request);
    }

    /**
     * A caller who is not a member of a course channel.
     *
     * @param request current request.
     * @return 403 with the code.
     */
    @ExceptionHandler(ChannelAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> forbidden(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.FORBIDDEN,
                NotificationsErrorCode.NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED, "FORBIDDEN",
                "The caller is not a member of the channel.", null, request);
    }

    /**
     * A body that does not carry the facts the rules need.
     *
     * @param exception refusal naming the field.
     * @param request current request.
     * @return 400 {@code VALIDATION_ERROR} with the field entry.
     */
    @ExceptionHandler(InvalidChatRequestException.class)
    public ResponseEntity<ProblemDetail> invalid(final InvalidChatRequestException exception,
                                                 final HttpServletRequest request) {
        return ChatProblems.respond(exception, "BAD_REQUEST", request);
    }
}
