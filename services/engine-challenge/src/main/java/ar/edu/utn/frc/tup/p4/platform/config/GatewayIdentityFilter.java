package ar.edu.utn.frc.tup.p4.platform.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ar.edu.utn.frc.tup.p4.platform.security.AgentContext;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads the identity already validated by the Gateway from X-* headers.
 * This microservice never validates or parses the JWT itself.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class GatewayIdentityFilter extends OncePerRequestFilter {

    /** Header value identifying a user principal. */
    private static final String PRINCIPAL_USER = "user";

    /** Header value identifying a service principal. */
    private static final String PRINCIPAL_SERVICE = "service";

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain)
            throws ServletException, IOException {
        SecurityContextHolder.clearContext();
        AgentContext.set(request.getHeader(IdentityHeaders.AGENT_CLIENT_ID));
        authenticationFor(request).ifPresent(authentication ->
                SecurityContextHolder.getContext().setAuthentication(authentication));
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
            AgentContext.clear();
        }
    }

    private Optional<UsernamePasswordAuthenticationToken> authenticationFor(HttpServletRequest request) {
        String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);
        if (PRINCIPAL_USER.equals(principalType)) {
            return userAuthentication(request);
        }
        if (PRINCIPAL_SERVICE.equals(principalType)) {
            return serviceAuthentication(request);
        }
        return Optional.empty();
    }

    private Optional<UsernamePasswordAuthenticationToken> userAuthentication(HttpServletRequest request) {
        String userId = request.getHeader(IdentityHeaders.USER_ID);
        String organization = request.getHeader(IdentityHeaders.ORGANIZATION_ID);
        if (!isUuid(userId) || organization != null && !isUuid(organization)) {
            return Optional.empty();
        }
        GatewayPrincipal principal = GatewayPrincipal.user(
                organization == null ? null : UUID.fromString(organization));
        return authoritiesFrom(request.getHeader(IdentityHeaders.USER_ROLES), false)
                .map(authorities -> authenticated(userId, authorities, principal));
    }

    private Optional<UsernamePasswordAuthenticationToken> serviceAuthentication(HttpServletRequest request) {
        String serviceId = request.getHeader(IdentityHeaders.SERVICE_ID);
        String organization = request.getHeader(IdentityHeaders.ORGANIZATION_ID);
        if (!isNonBlankWithoutWhitespace(serviceId)) {
            return Optional.empty();
        }
        if (organization != null && !isUuid(organization)) {
            return Optional.empty();
        }
        return authoritiesFrom(request.getHeader(IdentityHeaders.SERVICE_SCOPES), true)
                .map(authorities -> authenticated(serviceId, authorities, GatewayPrincipal.service(
                        organization == null ? null : UUID.fromString(organization))));
    }

    private UsernamePasswordAuthenticationToken authenticated(
            String principal, List<GrantedAuthority> authorities, GatewayPrincipal details) {
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
        authentication.setDetails(details);
        return authentication;
    }

    private Optional<List<GrantedAuthority>> authoritiesFrom(String header, boolean servicePrincipal) {
        if (header == null || header.isEmpty()) {
            return Optional.of(List.of());
        }

        String[] values = header.split(",", -1);
        Set<String> uniqueValues = new HashSet<>();
        List<GrantedAuthority> authorities = new ArrayList<>(values.length);
        for (String value : values) {
            if (!isNonBlankWithoutWhitespace(value) || !uniqueValues.add(value)) {
                return Optional.empty();
            }
            String authority = servicePrincipal && !"MS".equals(value)
                    ? value
                    : "ROLE_" + value;
            authorities.add(new SimpleGrantedAuthority(authority));
        }
        return Optional.of(List.copyOf(authorities));
    }

    private boolean isUuid(String value) {
        if (!isNonBlankWithoutWhitespace(value)) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isNonBlankWithoutWhitespace(String value) {
        return value != null && !value.isEmpty() && value.equals(value.trim())
                && value.chars().noneMatch(Character::isWhitespace);
    }
}
