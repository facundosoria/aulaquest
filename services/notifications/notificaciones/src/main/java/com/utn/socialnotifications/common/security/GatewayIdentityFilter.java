package com.utn.socialnotifications.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Builds the Authentication from the identity headers injected by the gateway. This service does
 * not validate the JWT: the gateway validates it and rewrites the reserved headers, so they are
 * trustworthy only while the port is not published.
 *
 * <p>Mirrors the integration template (rev 16): a user's {@code X-User-Roles} values become
 * {@code ROLE_*} authorities verbatim; service scopes keep {@code MS} as a {@code ROLE_MS} role and
 * the rest as bare authorities. When no known principal type is present the request stays
 * anonymous and the security chain decides the response.</p>
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class GatewayIdentityFilter extends OncePerRequestFilter {

    /** Prefix Spring Security expects on role-based authorities. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Principal type value used for service-to-service calls. */
    private static final String SERVICE_PRINCIPAL_TYPE = "service";

    /** Principal type value used for end-user calls. */
    private static final String USER_PRINCIPAL_TYPE = "user";

    /** Known gateway scopes mapped to their granted role. Any other scope stays verbatim. */
    private static final Map<String, String> SCOPE_TO_ROLE = Map.of(
            "MS", "ROLE_MS",
            "ADMIN", "ROLE_ADMIN"
    );

    /**
     * Runs again on an ASYNC dispatch. {@code OncePerRequestFilter} skips that dispatch by default,
     * so an SSE timeout or a closed client reached {@code AuthorizationFilter} with no identity and
     * the container logged Access Denied after the 200 was already committed.
     *
     * @return false so the identity headers are applied on the async dispatch too.
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain chain) throws ServletException, IOException {
        try {
            String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);
            if (USER_PRINCIPAL_TYPE.equals(principalType)) {
                authenticateUser(request);
            } else if (SERVICE_PRINCIPAL_TYPE.equals(principalType)) {
                authenticateService(request);
            }
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * Authenticates an end-user call, mapping {@code X-User-Roles} to {@code ROLE_*} authorities.
     * An absent or blank header leaves the user authenticated with no role, so role checks fail closed.
     *
     * @param request current request.
     */
    private void authenticateUser(final HttpServletRequest request) {
        GatewayPrincipal principal = new GatewayPrincipal(USER_PRINCIPAL_TYPE, request.getHeader(IdentityHeaders.USER_ID));
        UsernamePasswordAuthenticationToken auth = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, rolesFrom(request.getHeader(IdentityHeaders.USER_ROLES)));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    /**
     * Authenticates a service-to-service call, mapping its scopes to granted authorities.
     *
     * @param request current request.
     */
    private void authenticateService(final HttpServletRequest request) {
        GatewayPrincipal principal = new GatewayPrincipal(SERVICE_PRINCIPAL_TYPE, request.getHeader(IdentityHeaders.SERVICE_ID));
        UsernamePasswordAuthenticationToken auth = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, scopesFrom(request.getHeader(IdentityHeaders.SERVICE_SCOPES)));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    /**
     * Maps the comma-separated {@code X-User-Roles} values to {@code ROLE_*} authorities, prefixing
     * each value verbatim: the gateway already normalizes and de-duplicates them.
     *
     * @param header raw {@code X-User-Roles} value, possibly {@code null}.
     * @return the granted authorities, empty when no role is present.
     */
    private List<GrantedAuthority> rolesFrom(final String header) {
        return parts(header).stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(ROLE_PREFIX + role))
                .toList();
    }

    /**
     * Maps service scopes: {@code MS} becomes {@code ROLE_MS}; every other scope stays a bare authority.
     *
     * @param header raw {@code X-Service-Scopes} value, possibly {@code null}.
     * @return the granted authorities.
     */
    private List<GrantedAuthority> scopesFrom(final String header) {
        return parts(header).stream()
                .map(scope -> (GrantedAuthority) new SimpleGrantedAuthority(SCOPE_TO_ROLE.getOrDefault(scope, scope)))
                .toList();
    }

    /**
     * Splits a comma-separated header, trimming each part and discarding empty values.
     *
     * @param header raw header value, possibly {@code null}.
     * @return the non-empty trimmed parts, empty when the header is null or blank.
     */
    private static List<String> parts(final String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        return Arrays.stream(header.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .toList();
    }
}
