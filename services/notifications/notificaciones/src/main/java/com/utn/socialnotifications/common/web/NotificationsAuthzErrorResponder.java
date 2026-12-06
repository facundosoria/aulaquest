package com.utn.socialnotifications.common.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import com.utn.socialnotifications.chat.directory.global.GlobalDirectoryExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Uses the Notifications problem format for authorization-starter errors. */
@Component
public class NotificationsAuthzErrorResponder implements AuthzErrorResponder {

    /** Clock shared with the host error handler. */
    private final Clock clock;

    /** Gateway header names used to distinguish an unauthenticated caller from a permission denial. */
    private final AuthzProperties.Headers headers;

    /** Creates a responder with the system clock for direct tests. */
    public NotificationsAuthzErrorResponder() {
        this(Clock.systemUTC(), new AuthzProperties().getHeaders());
    }

    /** Creates a responder with an explicit clock and default gateway headers for direct tests. */
    public NotificationsAuthzErrorResponder(final Clock problemClock) {
        this(problemClock, new AuthzProperties().getHeaders());
    }

    /**
     * Creates a responder with the application clock.
     *
     * @param problemClock timestamp source shared with the host error handler.
     * @param properties authorization header configuration.
     */
    @Autowired
    public NotificationsAuthzErrorResponder(final Clock problemClock, final AuthzProperties properties) {
        this(problemClock, properties.getHeaders());
    }

    private NotificationsAuthzErrorResponder(final Clock problemClock, final AuthzProperties.Headers authzHeaders) {
        this.clock = problemClock;
        this.headers = authzHeaders;
    }

    /** Generic resource 404 shared with ordinary missing-row errors. */
    @Override
    public ResponseEntity<?> notFound() {
        HttpServletRequest request = currentRequest();
        var problem = Problems.resourceNotFound(request, clock);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** Permission denial uses the same 401/403 distinction as the host's Spring Security handler. */
    @Override
    public ResponseEntity<?> denied() {
        HttpServletRequest request = currentRequest();
        AuthzIdentity identity = AuthzIdentity.from(request, headers);
        boolean unauthenticated = !identity.valid() && !identity.excluded();
        if (!unauthenticated && isDirectoryBrowseEndpoint(request)) {
            var refusal = GlobalDirectoryExceptionHandler.participantsOnly(request);
            return ResponseEntity.status(refusal.getStatus())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(refusal);
        }
        var problem = SecurityProblems.problem(unauthenticated, request);
        if (isAppealEndpoint(request)) {
            problem.setProperty("error", unauthenticated ? HttpStatus.UNAUTHORIZED.name() : HttpStatus.FORBIDDEN.name());
            problem.setProperty("message", problem.getDetail());
        }
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** The directory list and course chips refuse a role with their own problem; {@code /people} stays generic. */
    private static boolean isDirectoryBrowseEndpoint(final HttpServletRequest request) {
        if (request == null || request.getRequestURI() == null) {
            return false;
        }
        final String uri = request.getRequestURI();
        return uri.endsWith("/chat/directory") || uri.endsWith("/chat/directory/courses");
    }

    private static boolean isAppealEndpoint(final HttpServletRequest request) {
        return request != null && request.getRequestURI() != null
                && request.getRequestURI().contains("/chat/professor/");
    }

    private static HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }
}
