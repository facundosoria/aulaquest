package com.utn.socialnotifications.common.security;

import com.utn.socialnotifications.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies the organization receiving rule before any handler runs.
 *
 * <ul>
 *   <li>{@code X-Organization-Id} (written by the Gateway from the signed token claim) is the only source of
 *       the organization.</li>
 *   <li>An {@code organization_id} query is only compared with it: a different one is a 403
 *       {@code organization-mismatch}; an absent one passes; a malformed one is a 400.</li>
 *   <li>A service calling an organization-scoped route without the header gets a 403
 *       {@code organization-required}. Routes in {@link #ORGLESS_SERVICE_ROUTES} are exempt.</li>
 * </ul>
 */
@Component
public class OrganizationContextInterceptor implements HandlerInterceptor {

    /** Query parameter a caller may use to assert its organization. */
    static final String ORGANIZATION_QUERY = "organization_id";

    /** Anonymous endpoints; they do not acquire organization context from a query or header. */
    static final List<String> PUBLIC_ROUTES = List.of(
            "/api/notifications/public",
            "/api/notifications/public/**");

    /** Global notification catalogs and platform operations, which do not own tenant data. */
    static final List<String> PLATFORM_ROUTES = List.of(
            "/api/notifications/admin/notification-templates/**",
            "/api/notifications/admin/notification-categories/**",
            "/api/notifications/admin/notification-triggers/**",
            "/api/notifications/admin/dlt/**",
            "/api/notifications/admin/retention/**");

    /**
     * Routes a service reaches without a tenant: template rendering (global catalog),
     * and the mail delivery log and bounce intake, which are keyed by the mail event.
     */
    static final List<String> ORGLESS_SERVICE_ROUTES = List.of(
            "/api/notifications/internal/render",
            "/api/notifications/mailing/**",
            "/api/notifications/*/mailing/**");

    private final AntPathMatcher matcher = new AntPathMatcher();

    @Override
    public boolean preHandle(final HttpServletRequest request, final HttpServletResponse response,
                             final Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        if (matches(PUBLIC_ROUTES, request)) {
            return true;
        }
        final String header = request.getHeader(IdentityHeaders.ORGANIZATION_ID);
        final UUID headerOrganization = parseHeader(header);
        final String query = request.getParameter(ORGANIZATION_QUERY);
        if (matches(ORGLESS_SERVICE_ROUTES, request)) {
            return true;
        }
        if (matches(PLATFORM_ROUTES, request)) {
            if (query != null) {
                validateQuery(query);
                if (headerOrganization != null) {
                    compare(query, headerOrganization, false);
                }
            }
            return true;
        }
        if (query != null) {
            compare(query, headerOrganization, isService());
        } else if (headerOrganization == null && isService()) {
            throw ApiException.organizationRequired();
        }
        return true;
    }

    private void compare(final String query, final UUID headerOrganization, final boolean service) {
        final UUID asserted = validateQuery(query);
        if (headerOrganization == null) {
            if (service) {
                throw ApiException.organizationRequired();
            }
            return;
        }
        if (!asserted.equals(headerOrganization)) {
            throw ApiException.organizationMismatch();
        }
    }

    private UUID validateQuery(final String query) {
        try {
            return UUID.fromString(query.trim());
        } catch (IllegalArgumentException malformed) {
            throw ApiException.organizationQueryMalformed();
        }
    }

    private boolean matches(final List<String> patterns, final HttpServletRequest request) {
        final String path = request.getRequestURI();
        return patterns.stream().anyMatch(pattern -> matcher.match(pattern, path));
    }

    private static boolean isService() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof GatewayPrincipal principal
                && principal.isService();
    }

    private static UUID parseHeader(final String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(header.trim());
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
