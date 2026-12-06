package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.configs.filters.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import lombok.NoArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * What is left of the service checks once the authz starter decides for the
 * persons. The starter returns at once for a {@code service} principal, so
 * every migrated route keeps a guard for services next to its permission:
 * {@link #permits} on the routes that accept a service (it needs the
 * {@code MS} scope, as the role check did) and {@link #personsOnly} on the
 * rest (no service, as the role check did, since a service only holds
 * {@code ROLE_MS}). A person passes both: their permission is the starter's
 * to decide. Used from {@code @PreAuthorize}.
 *
 * <p>The principal type is the same {@code X-Principal-Type} header the
 * gateway identity filter and the starter read, so the three agree on who is
 * a service. Without a request the guards fail closed.</p>
 */
@NoArgsConstructor
@Component("serviceCallerGuard")
public class ServiceCallerGuard {

    /**
     * The {@code @PreAuthorize} expression that applies this guard.
     */
    public static final String PRE_AUTHORIZE = "@serviceCallerGuard.permits(authentication)";

    /**
     * The {@code @PreAuthorize} expression of a route that no service may call.
     */
    public static final String PERSONS_ONLY = "@serviceCallerGuard.personsOnly()";

    /**
     * Tells whether the caller may continue to a route that accepts a
     * service next to the persons.
     *
     * @param authentication authentication built from the gateway headers
     * @return {@code true} for a person, and for a service that holds {@code MS}
     */
    public boolean permits(Authentication authentication) {
        return isPerson(currentRequest()) || holdsMs(authentication);
    }

    /**
     * Tells whether the caller may continue to a route that only persons
     * use. The starter lets every service principal through, whereas the
     * role check this replaces refused it (a service only ever holds
     * {@code ROLE_MS}, which these routes did not list).
     *
     * @return {@code true} for a person, {@code false} for a service or
     *     without a request
     */
    public boolean personsOnly() {
        return isPerson(currentRequest());
    }

    /**
     * Tells whether the request carries a principal other than a service.
     *
     * @param request request being served, may be {@code null}
     * @return {@code true} when there is a request and it is not from a service
     */
    private static boolean isPerson(HttpServletRequest request) {
        return request != null
                && !GatewayIdentityFilter.PRINCIPAL_TYPE_SERVICE
                        .equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE));
    }

    /**
     * Tells whether the authentication holds the {@code MS} role.
     *
     * @param authentication built from the gateway headers, may be {@code null}
     * @return {@code true} when {@code ROLE_MS} is granted
     */
    private static boolean holdsMs(Authentication authentication) {
        return authentication != null
                && UserRole.fromAuthorities(authentication.getAuthorities()).contains(UserRole.MS);
    }

    /**
     * Reads the request being served, if any.
     *
     * @return the current servlet request, or {@code null} outside a request
     */
    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest() : null;
    }
}
