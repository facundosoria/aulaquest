package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.NoArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Filter that consumes the API Gateway identity headers (X-Principal-Type,
 * X-User-Id, X-User-Roles, X-Service-Id, X-Service-Scopes) and builds
 * Spring Security Authentication.
 *
 * <p>This service does NOT validate the JWT. Its Authentication comes
 * EXCLUSIVELY from the X-* headers injected by the Gateway. What makes them
 * trustworthy is that the port is NOT published (no {@code ports:}).</p>
 */
@Component
@NoArgsConstructor
public class GatewayIdentityFilter extends OncePerRequestFilter {

    /**
     * Principal type constant for human users.
     */
    public static final String PRINCIPAL_TYPE_USER = "user";

    /**
     * Principal type constant for microservices.
     */
    public static final String PRINCIPAL_TYPE_SERVICE = "service";

    /**
     * Processes request and builds security authentication from gateway headers.
     *
     * @param request current HTTP request
     * @param response current HTTP response
     * @param filterChain filter chain
     * @throws ServletException in case of servlet errors
     * @throws IOException in case of I/O errors
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);

        if (PRINCIPAL_TYPE_USER.equals(principalType)) {
            authenticate(request.getHeader(IdentityHeaders.USER_ID),
                    rolesOf(request.getHeader(IdentityHeaders.USER_ROLES)));
        } else if (PRINCIPAL_TYPE_SERVICE.equals(principalType)) {
            authenticate(request.getHeader(IdentityHeaders.SERVICE_ID),
                    scopesOf(request.getHeader(IdentityHeaders.SERVICE_SCOPES)));
        }
        // No headers -> public route. Does not authenticate and does not fail.

        filterChain.doFilter(request, response);
    }

    /**
     * Forces this filter to also run on the ASYNC re-dispatch (AD13), instead of
     * the {@link OncePerRequestFilter} default of skipping it. Identity comes
     * exclusively from the gateway {@code X-*} headers, which are still present
     * on the ASYNC re-dispatch of the same request (e.g. after an
     * {@code SseEmitter} completes), so re-running this filter rebuilds
     * authentication from the same source of truth instead of leaving the
     * re-dispatch anonymous.
     *
     * @return {@code false}, so Spring Security's {@code AuthorizationFilter}
     *     keeps evaluating an authenticated context on the ASYNC re-dispatch
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    /**
     * Sets the security context authentication for the given principal and
     * authorities, when the principal is present.
     *
     * @param principal the resolved principal (user id or service id)
     * @param authorities the resolved granted authorities
     */
    private void authenticate(String principal, List<GrantedAuthority> authorities) {
        if (principal == null || principal.isBlank()) {
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    }

    /**
     * Maps a comma-separated {@code X-User-Roles} header into one
     * {@code ROLE_}-prefixed granted authority per known role, through the
     * same parser the services use (US-5214 T01): {@code PROFESSOR} and
     * {@code ROLE_PROFESSOR} both yield {@code ROLE_PROFESSOR}, and values
     * that are not a {@link UserRole} grant nothing. {@code MS} is dropped:
     * it is the role of a service (DEC-006), so only {@link #scopesOf} grants
     * it (US-5214 T05).
     *
     * @param header the raw header value
     * @return the resolved granted authorities
     */
    private List<GrantedAuthority> rolesOf(String header) {
        return UserRole.fromHeader(header).stream()
                .filter(role -> role != UserRole.MS)
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority(role.authority()))
                .toList();
    }

    /**
     * Maps a comma-separated {@code X-Service-Scopes} header into granted
     * authorities: {@code MS} is a role (-&gt; {@code ROLE_MS}), the rest are
     * bare authorities. A scope that already starts with {@code ROLE_} is
     * dropped, so a service can only hold a role through {@code MS} and never,
     * for example, {@code ROLE_ADMIN} (US-5214 T02).
     *
     * @param header the raw header value
     * @return the resolved granted authorities
     */
    private List<GrantedAuthority> scopesOf(String header) {
        return parts(header).stream()
                .filter(s -> !s.startsWith(UserRole.ROLE_PREFIX))
                .<GrantedAuthority>map(s -> new SimpleGrantedAuthority(
                        UserRole.MS.name().equals(s) ? UserRole.MS.authority() : s))
                .toList();
    }

    /**
     * Splits a comma-separated header value into trimmed, non-blank parts.
     *
     * @param header the raw header value
     * @return the list of trimmed parts, or an empty list when blank
     */
    private List<String> parts(String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        return Arrays.stream(header.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
