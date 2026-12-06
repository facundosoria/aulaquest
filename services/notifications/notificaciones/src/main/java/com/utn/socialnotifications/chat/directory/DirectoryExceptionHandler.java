package com.utn.socialnotifications.chat.directory;

import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.AdviceOrder;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * HTTP mapping for the Users directory refusals (HU3/5, T04): the common contract plus the legacy
 * {@code reason}.
 */
@RestControllerAdvice
@Order(AdviceOrder.DIRECTORY)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class DirectoryExceptionHandler {

    /**
     * A lookup that found no account.
     *
     * @param request current request.
     * @return 404 with the code.
     */
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ProblemDetail> missing(final HttpServletRequest request) {
        return ChatProblems.respond(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOTIFICATIONS_CHAT_USER_NOT_FOUND,
                "NOT_FOUND", "The user does not exist.", null, request);
    }

    /**
     * A directory request the Users service refused or could not serve.
     *
     * @param exception the refusal.
     * @param request current request.
     * @return the status it carries, with the code that matches it.
     */
    @ExceptionHandler(UserDirectoryException.class)
    public ResponseEntity<ProblemDetail> upstream(final UserDirectoryException exception,
                                                  final HttpServletRequest request) {
        HttpStatusCode status = HttpStatusCode.valueOf(exception.status());
        NotificationsErrorCode code;
        String detail;
        if (status.value() == HttpStatus.FORBIDDEN.value()) {
            code = NotificationsErrorCode.FORBIDDEN;
            detail = "The Users service refused the lookup.";
        } else if (status.value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
            code = NotificationsErrorCode.NOTIFICATIONS_DIRECTORY_RATE_LIMITED;
            detail = "The Users service is rate-limiting lookups.";
        } else if (status.is4xxClientError()) {
            code = NotificationsErrorCode.BAD_REQUEST;
            detail = "The Users service rejected the lookup.";
        } else {
            code = NotificationsErrorCode.NOTIFICATIONS_DIRECTORY_UNAVAILABLE;
            detail = "The Users service is not available.";
        }
        return ChatProblems.respond(status, code, exception.reason(), detail, null, request);
    }
}
