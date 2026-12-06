package ar.edu.utn.frc.tup.p4.community.shared.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * DEC-08: this service does NOT validate the JWT. Its Authentication comes
 * EXCLUSIVELY from the X-* headers injected by the gateway. What makes them
 * trustworthy is that the port is not published (no {@code ports:}).
 */
@Component
public final class GatewayIdentityFilter extends OncePerRequestFilter {

    /** Value of {@code X-Principal-Type} for a person. */
    private static final String TYPE_USER = "user";

    /** Value of {@code X-Principal-Type} for a service. */
    private static final String TYPE_SERVICE = "service";

    /** Scope marker the gateway sends for service principals. */
    private static final String MS_MARKER = "MS";

    /** Authority prefix Spring Security expects for roles. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Package-private: instantiated by Spring (and tests in this package). */
    GatewayIdentityFilter() {
        super();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest req, final HttpServletResponse res,
            final FilterChain chain) throws ServletException, IOException {
        final String principalType = req.getHeader(IdentityHeaders.PRINCIPAL_TYPE);

        if (TYPE_USER.equals(principalType)) {
            final UUID userId = parseUuid(req.getHeader(IdentityHeaders.USER_ID));
            final String organizationHeader = req.getHeader(IdentityHeaders.ORGANIZATION_ID);
            final UUID organizationId = parseUuid(organizationHeader);
            final List<String> roles = parts(req.getHeader(IdentityHeaders.USER_ROLES));
            final boolean validOrganization = organizationHeader == null || organizationId != null;
            if (userId != null && validOrganization) {
                authenticate(GatewayPrincipal.person(userId, organizationId, Set.copyOf(roles)), rolesOf(roles));
            }
        } else if (TYPE_SERVICE.equals(principalType)) {
            final String serviceId = req.getHeader(IdentityHeaders.SERVICE_ID);
            final List<String> scopes = parts(req.getHeader(IdentityHeaders.SERVICE_SCOPES));
            if (serviceId != null && !serviceId.isBlank()) {
                authenticate(GatewayPrincipal.service(serviceId, Set.copyOf(scopes)), scopesOf(scopes));
            }
        }
        // No headers or unusable identity: does not authenticate and does not fail.

        chain.doFilter(req, res);
    }

    private void authenticate(final GatewayPrincipal principal, final List<GrantedAuthority> authorities) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    }

    private UUID parseUuid(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private List<GrantedAuthority> rolesOf(final List<String> roles) {
        return roles.stream()
                .<GrantedAuthority>map(r -> new SimpleGrantedAuthority(ROLE_PREFIX + r))
                .toList();
    }

    // DEC-05: MS is a ROLE (becomes ROLE_MS); scopes are bare authorities.
    private List<GrantedAuthority> scopesOf(final List<String> scopes) {
        return scopes.stream()
                .<GrantedAuthority>map(s -> new SimpleGrantedAuthority(
                        MS_MARKER.equals(s) ? ROLE_PREFIX + MS_MARKER : s))
                .toList();
    }

    private List<String> parts(final String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        return Arrays.stream(header.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
