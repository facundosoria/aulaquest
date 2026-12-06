package com.utn.socialnotifications.support;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionAdvisor;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.time.Clock;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Test adapters for exercising the authorization starter in standalone MVC tests. */
public final class AuthzTestSecurity {

    private AuthzTestSecurity() {
    }

    /** Creates the starter's real permission advisor in legacy-role mode. */
    public static PermissionAdvisor legacyRolePermissionAdvisor() {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.OFF);
        return permissionAdvisor(properties, userId -> {
            throw new UsersUnavailableException();
        });
    }

    /** Creates the starter's permission advisor with a test-controlled permission source. */
    public static PermissionAdvisor permissionAdvisor(
            final AuthzProperties.Mode mode,
            final PermissionSource permissionSource) {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(mode);
        return permissionAdvisor(properties, permissionSource);
    }

    private static PermissionAdvisor permissionAdvisor(
            final AuthzProperties properties,
            final PermissionSource permissionSource) {
        final PermissionCache cache = new PermissionCache(permissionSource, Clock.systemUTC(), properties.getCache());
        final PermissionEvaluator evaluator = new PermissionEvaluator(properties, cache,
                LegacyAuthorization.headerRoles(), new DecisionLogger());
        return new PermissionAdvisor(evaluator, properties.getHeaders());
    }

    /** Mirrors the test's Authentication into the gateway headers consumed by the starter. */
    public static Filter authenticationHeaders() {
        return (request, response, chain) -> {
            if (!(request instanceof HttpServletRequest httpRequest)) {
                chain.doFilter(request, response);
                return;
            }
            final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !(authentication.getPrincipal() instanceof GatewayPrincipal principal)
                    || !"user".equals(principal.type())) {
                chain.doFilter(request, response);
                return;
            }
            final String roles = authentication.getAuthorities().stream()
                    .map(authority -> authority.getAuthority())
                    .filter(authority -> authority.startsWith("ROLE_"))
                    .map(authority -> authority.substring("ROLE_".length()))
                    .collect(Collectors.joining(","));
            final HttpServletRequest wrappedRequest = new HttpServletRequestWrapper(httpRequest) {
                @Override
                public String getHeader(final String name) {
                    final String supplied = super.getHeader(name);
                    if (supplied != null) {
                        return supplied;
                    }
                    if (IdentityHeaders.PRINCIPAL_TYPE.equals(name)) {
                        return principal.type();
                    }
                    if (IdentityHeaders.USER_ID.equals(name)) {
                        return principal.subjectId();
                    }
                    if (IdentityHeaders.USER_ROLES.equals(name)) {
                        return roles;
                    }
                    return null;
                }
            };
            chain.doFilter(wrappedRequest, response);
        };
    }
}
