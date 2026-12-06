package ar.edu.utn.frc.tup.p4.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * DEC-08 — This service does NOT validate the JWT. Its Authentication
 * comes EXCLUSIVELY from the X-* headers injected by the Gateway.
 * What makes them trustworthy is that the port is NOT published.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class GatewayIdentityFilter extends OncePerRequestFilter {

    /**
     * X-Principal-Type value for an end user.
     */
    private static final String USER_TYPE = "user";

    /**
     * X-Principal-Type value for a service.
     */
    private static final String SERVICE_TYPE = "service";

    /** X-Principal-Type value for an assessment attempt. */
    private static final String ASSESSMENT_TYPE = "assessment";

    /** Role that only a service can hold. */
    private static final String MS_ROLE = "MS";

    /** Prefix Spring Security adds to role names. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Configured private API prefix. */
    private final String privatePath;

    /**
     * Creates the gateway identity filter.
     * @param privateApiPath configured private API prefix
     */
    public GatewayIdentityFilter(@Value("${app.api.private-path}") String privateApiPath) {
        this.privatePath = privateApiPath.endsWith("/")
                ? privateApiPath.substring(0, privateApiPath.length() - 1) : privateApiPath;
    }

    /**
     * Translates the gateway headers into a Spring Authentication.
     * @param request the incoming request
     * @param response the outgoing response
     * @param chain the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException if the request I/O fails
     */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);

        if (USER_TYPE.equals(principalType)) {
            authenticate(request.getHeader(IdentityHeaders.USER_ID),
                    rolesFrom(request.getHeader(IdentityHeaders.USER_ROLES)));
        } else if (SERVICE_TYPE.equals(principalType)) {
            authenticate(request.getHeader(IdentityHeaders.SERVICE_ID),
                    scopesFrom(request.getHeader(IdentityHeaders.SERVICE_SCOPES)));
        } else if (ASSESSMENT_TYPE.equals(principalType) && isPrivateAssessmentRoute(request)) {
            authenticate(request.getHeader(IdentityHeaders.ATTEMPT_ID),
                    scopesFrom(request.getHeader(IdentityHeaders.ASSESSMENT_SCOPES)));
        }
        // No headers -> public route. It does not authenticate and does not fail.

        chain.doFilter(request, response);
    }

    private boolean isPrivateAssessmentRoute(HttpServletRequest request) {
        return request.getRequestURI().startsWith(privatePath + "/assessment/");
    }

    private void authenticate(String principal, List<GrantedAuthority> authorities) {
        if (principal == null || principal.isBlank()) {
            // A blank id is no identity: callers would share one empty owner id.
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    }

    /**
     * Converts the roles header into ROLE_* authorities. The MS role is
     * reserved to services, so a user cannot carry it. ROLE_PERSON comes
     * from the trusted user type, even when the user has no legacy roles.
     * @param header the X-User-Roles header, may be null
     * @return the role authorities
     */
    private List<GrantedAuthority> rolesFrom(String header) {
        return Stream.concat(Stream.of(new SimpleGrantedAuthority("ROLE_PERSON")),
                splitHeader(header).stream()
                        .filter(role -> !MS_ROLE.equals(role) && !"PERSON".equals(role))
                        .map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role)))
                .map(GrantedAuthority.class::cast).toList();
    }

    /**
     * Converts the scopes header into authorities. DEC-05: MS is a
     * ROLE (-> ROLE_MS); scopes are bare authorities. A scope that starts
     * with ROLE_ is ignored so that it cannot pass a role check.
     * @param header the X-Service-Scopes header, may be null
     * @return the service authorities
     */
    private List<GrantedAuthority> scopesFrom(String header) {
        return splitHeader(header).stream()
                .filter(scope -> !scope.startsWith(ROLE_PREFIX))
                .<GrantedAuthority>map(scope -> new SimpleGrantedAuthority(
                        MS_ROLE.equals(scope) ? ROLE_PREFIX + MS_ROLE : scope))
                .toList();
    }

    /**
     * Splits a comma-separated header into non-empty values.
     * @param header the header to split, may be null
     * @return the list of values, empty when there is no header
     */
    private List<String> splitHeader(String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        return Arrays.stream(header.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
