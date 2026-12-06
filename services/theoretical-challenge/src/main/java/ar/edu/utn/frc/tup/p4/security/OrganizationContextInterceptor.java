package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * HU112 - Every private route reaches its handler only with a valid organization assertion.
 *
 * <p>The gateway injects {@code X-Organization-Id} for tenant users and services. A service without it gets the
 * typed 403 required by the organization-context contract. A person without it keeps the generic 404 used for a
 * missing row. Public routes and the actuator are not intercepted.</p>
 */
public final class OrganizationContextInterceptor implements HandlerInterceptor {

    /** The message of the 404, the generic one of a missing row. */
    private final String notFoundMessage;

    /**
     * Builds the interceptor with the message of its 404.
     *
     * @param message the not-found message, {@link OrganizationGuard#NO_CONTEXT}
     */
    public OrganizationContextInterceptor(final String message) {
        this.notFoundMessage = message;
    }

    /**
     * Rejects a private tenant call without organization before the handler runs.
     *
     * @param request  the request
     * @param response the response
     * @param handler  the handler that would run
     * @return {@code true} to continue
     * @throws OrganizationContextException a service has no organization
     */
    @Override
    public boolean preHandle(final HttpServletRequest request, final HttpServletResponse response,
                             final Object handler) {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof GatewayPrincipal principal
                && principal.organizationId() == null) {
            if (principal.isService()) {
                throw new OrganizationContextException(HttpStatus.FORBIDDEN, OrganizationContextException.REQUIRED,
                        "el servicio debe enviar una organización válida");
            }
            if (principal.isUser()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, notFoundMessage);
            }
        }
        return true;
    }
}
