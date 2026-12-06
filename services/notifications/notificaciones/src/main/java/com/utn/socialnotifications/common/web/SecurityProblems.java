package com.utn.socialnotifications.common.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * The 401 and 403 bodies, shared by the Spring Security handlers (which write the response by hand)
 * and by {@link GlobalExceptionHandler} (method security denials raised inside a controller).
 *
 * <p>{@code type} keeps the URIs the frontend interceptor already reacts to.
 */
public final class SecurityProblems {

    private SecurityProblems() {
        // Static helpers only.
    }

    /**
     * Builds the denial problem.
     *
     * @param anonymous {@code true} when the caller has no identity (401), {@code false} for 403.
     * @param request current request.
     * @return the problem.
     */
    public static ProblemDetail problem(final boolean anonymous, final HttpServletRequest request) {
        if (anonymous) {
            return Problems.of(HttpStatus.UNAUTHORIZED, NotificationsErrorCode.UNAUTHENTICATED)
                    .type(ErrorTypes.NOT_AUTHENTICATED)
                    .title("Not authenticated")
                    .detail("The request carries no valid identity headers.")
                    .build(request);
        }
        return Problems.of(HttpStatus.FORBIDDEN, NotificationsErrorCode.FORBIDDEN)
                .type(ErrorTypes.ACCESS_DENIED)
                .title("Access denied")
                .detail("You do not have permission for this operation.")
                .build(request);
    }

    /**
     * Writes the denial problem to the response.
     *
     * @param anonymous {@code true} for 401, {@code false} for 403.
     * @param request current request.
     * @param response response to write.
     * @throws IOException when the body cannot be written.
     */
    public static void write(final boolean anonymous, final HttpServletRequest request,
                             final HttpServletResponse response) throws IOException {
        Problems.write(problem(anonymous, request), response);
    }
}
