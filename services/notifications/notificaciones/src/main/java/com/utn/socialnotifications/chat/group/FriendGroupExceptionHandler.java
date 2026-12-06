package com.utn.socialnotifications.chat.group;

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
 * Refusals of the friend group invitations as RFC 9457 problems. Only the invitations' own
 * refusals are handled here: a blocked pair, a bad body or a room the caller cannot see keep the
 * answers the chat advices already give them.
 */
@RestControllerAdvice(assignableTypes = FriendGroupController.class)
@Order(AdviceOrder.DIRECTORY)
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class FriendGroupExceptionHandler {

    /**
     * A refusal of the invitations.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler({GroupInvitationNotFoundException.class, GroupInvitationDecidedException.class})
    public ResponseEntity<ProblemDetail> refused(final ChatException exception, final HttpServletRequest request) {
        return ChatProblems.respond(exception, ChatProblems.errorName(exception.status()), request);
    }
}
