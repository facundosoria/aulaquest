package com.utn.socialnotifications.chat.web;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/**
 * Builds the chat error bodies: the common contract plus the legacy {@code reason} the chat frontend
 * reads today. {@code reason} is removed once the frontend reads {@code code}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChatProblems {

    /** Legacy field of the chat bodies. */
    public static final String REASON = "reason";

    private ChatProblems() {
        // Static helpers only.
    }

    /**
     * Builds a chat refusal.
     *
     * @param status HTTP status.
     * @param code contract code.
     * @param reason legacy reason value.
     * @param detail human sentence, without identifiers.
     * @param params variable data, may be {@code null}.
     * @param request current request.
     * @return the response.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public static ResponseEntity<ProblemDetail> respond(final HttpStatusCode status, final NotificationsErrorCode code,
                                                       final String reason, final String detail,
                                                       final Map<String, Object> params,
                                                       final HttpServletRequest request) {
        return ResponseEntity.status(status).body(Problems.of(status, code)
                .detail(detail)
                .params(params)
                .legacy(REASON, reason)
                .build(request));
    }

    /**
     * Builds the response of a {@link ChatException} with the legacy {@code reason}.
     *
     * @param exception refusal.
     * @param reason legacy reason value.
     * @param request current request.
     * @return the response.
     */
    public static ResponseEntity<ProblemDetail> respond(final ChatException exception, final String reason,
                                                       final HttpServletRequest request) {
        return ResponseEntity.status(exception.status()).body(problem(exception)
                .legacy(REASON, reason)
                .build(request));
    }

    /**
     * Starts the problem of a {@link ChatException}, open for legacy fields.
     *
     * @param exception refusal.
     * @return the builder.
     */
    public static Problems problem(final ChatException exception) {
        return Problems.of(exception.status(), exception.code())
                .detail(exception.getMessage())
                .params(exception.params())
                .errors(exception.errors());
    }

    /**
     * Legacy {@code error} value of the appeal bodies, which is the status name.
     *
     * @param status HTTP status.
     * @return the status name, such as {@code BAD_REQUEST}.
     */
    public static String errorName(final HttpStatusCode status) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        return resolved == null ? String.valueOf(status.value()) : resolved.name();
    }
}
