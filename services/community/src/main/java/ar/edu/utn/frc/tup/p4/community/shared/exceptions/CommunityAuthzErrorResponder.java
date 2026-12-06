package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Adapts authorization starter errors to the community RFC 9457 error contract. */
@Component
public final class CommunityAuthzErrorResponder implements AuthzErrorResponder {

    /** Existing community problem document builder. */
    private final GlobalExceptionHandler handler;

    /**
     * Creates the adapter.
     * @param exceptionHandler existing community exception handler
     */
    public CommunityAuthzErrorResponder(final GlobalExceptionHandler exceptionHandler) {
        this.handler = exceptionHandler;
    }

    /** {@inheritDoc} */
    @Override
    public ResponseEntity<?> notFound() {
        return handler.handleCommunity(CommunityException.notFound("Resource not found"), request());
    }

    /** {@inheritDoc} */
    @Override
    public ResponseEntity<?> denied() {
        return handler.handleCommunity(CommunityException.accessDenied("Access denied"), request());
    }

    private HttpServletRequest request() {
        final var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        throw new IllegalStateException("Authorization errors require an HTTP request");
    }
}
