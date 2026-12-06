package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.controllers.ErrorTypes;
import ar.edu.utn.frc.tup.p4.controllers.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Keeps authorization-starter errors in Courses' shared problem response format. */
@Component
@Primary
public final class CourseAuthzErrorResponder implements AuthzErrorResponder {

    /** Gateway identity header names configured for the starter. */
    private final AuthzProperties.Headers headers;

    /**
     * Creates the responder.
     *
     * @param properties authorization starter properties
     */
    public CourseAuthzErrorResponder(final AuthzProperties properties) {
        this.headers = properties.getHeaders();
    }

    @Override
    public ResponseEntity<?> notFound() {
        return response(HttpStatus.NOT_FOUND, ErrorTypes.RESOURCE_NOT_FOUND,
                "The requested resource was not found.");
    }

    @Override
    public ResponseEntity<?> denied() {
        HttpServletRequest request = currentRequest();
        AuthzIdentity identity = AuthzIdentity.from(request, headers);
        boolean unauthenticated = !identity.valid() && !identity.excluded();
        HttpStatus status = unauthenticated ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
        return response(status, unauthenticated ? ErrorTypes.NOT_AUTHENTICATED : ErrorTypes.ACCESS_DENIED,
                unauthenticated ? "Authentication is required." : "Access is denied.");
    }

    private ResponseEntity<?> response(final HttpStatus status, final java.net.URI type, final String detail) {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return ResponseEntity.status(status).build();
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemResponses.problem(status, type, detail, request));
    }

    private static HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }
}
