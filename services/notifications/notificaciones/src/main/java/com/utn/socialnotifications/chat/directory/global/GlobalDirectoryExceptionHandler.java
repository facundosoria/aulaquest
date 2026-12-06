package com.utn.socialnotifications.chat.directory.global;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.ErrorTypes;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import com.utn.socialnotifications.common.web.SecurityProblems;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Errors of the global chat directory as RFC 9457 problems: 400 for an invalid filter and 403 for a
 * course the caller is not in or a role the directory does not serve.
 */
@RestControllerAdvice(assignableTypes = GlobalDirectoryController.class)
@Order(AdviceOrder.DIRECTORY)
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class GlobalDirectoryExceptionHandler {

    /**
     * Why the role was refused. It names no route on purpose: the paths this service sees are not
     * the ones a client reaches through the gateway, so a literal path here would send callers to a
     * 404. The allowed roles travel in {@code params}.
     */
    static final String PARTICIPANTS_ONLY_DETAIL = "The chat directory lists students and professors, and only "
            + "they can browse it or filter it by course. Any signed-in role can still look up the names "
            + "of people by id.";

    /**
     * A refusal of the directory.
     *
     * @param exception refusal.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(ChatException.class)
    public ResponseEntity<ProblemDetail> refused(final ChatException exception, final HttpServletRequest request) {
        return ChatProblems.respond(exception, ChatProblems.errorName(exception.status()), request);
    }

    /**
     * A role the directory does not serve, such as an administrator opening the list or the course
     * chips. The generic 403 only said "no permission"; this one names the rule and the allowed
     * roles. It keeps the {@code access-denied} type and title the frontend
     * interceptor already reacts to, so only {@code code}, {@code detail} and {@code params} change.
     *
     * @param request current request.
     * @return 403 {@code NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY}; the usual 401 without identity.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> notAParticipant(final HttpServletRequest request) {
        if (anonymous()) {
            final ProblemDetail problem = SecurityProblems.problem(true, request);
            return ResponseEntity.status(problem.getStatus()).body(problem);
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(participantsOnly(request));
    }

    /**
     * The 403 problem of a role the directory does not serve.
     *
     * @param request current request.
     * @return the {@code NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY} problem.
     */
    public static ProblemDetail participantsOnly(final HttpServletRequest request) {
        return Problems
                .of(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY)
                .type(ErrorTypes.ACCESS_DENIED)
                .title("Access denied")
                .detail(PARTICIPANTS_ONLY_DETAIL)
                .params(Map.<String, Object>of("allowedRoles", GlobalDirectoryController.PARTICIPANT_ROLES))
                .legacy(ChatProblems.REASON, HttpStatus.FORBIDDEN.name())
                .build(request);
    }

    private static boolean anonymous() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken;
    }
}
