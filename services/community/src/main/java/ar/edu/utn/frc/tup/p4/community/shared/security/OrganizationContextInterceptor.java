package ar.edu.utn.frc.tup.p4.community.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Requires an organization for person requests before permission advice runs. */
@Component
public final class OrganizationContextInterceptor implements HandlerInterceptor {

    /** Organization policy for the current deployment mode. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Creates the interceptor.
     * @param pOrganizationPolicy configured organization policy
     */
    public OrganizationContextInterceptor(final OrganizationPolicy pOrganizationPolicy) {
        this.organizationPolicy = pOrganizationPolicy;
    }

    /** {@inheritDoc} */
    @Override
    public boolean preHandle(final HttpServletRequest request, final HttpServletResponse response,
            final Object handler) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final Object principal = authentication == null ? null : authentication.getPrincipal();
        if (principal instanceof GatewayPrincipal gatewayPrincipal && gatewayPrincipal.isPerson()) {
            organizationPolicy.forPerson(gatewayPrincipal);
        }
        return true;
    }
}
