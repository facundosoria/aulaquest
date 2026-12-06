package com.utn.tpi.roadmap.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.NoArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Arma la identidad a partir de los headers que inyecta el Gateway (§4.4).
 * El Gateway autentica y reemplaza estos headers; el micro solo autoriza.
 * Solo es seguro porque el micro no publica puertos fuera de la red privada.
 */
@NoArgsConstructor
public final class GatewayHeadersFilter extends OncePerRequestFilter {

    /** Prefijo que exigen {@code hasRole} y {@code hasAnyRole}. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Usuario propagado por el Gateway. */
    private static final String USER = "user";

    /** Servicio propagado por el Gateway. */
    private static final String SERVICE = "service";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String type = request.getHeader("X-Principal-Type");
        if (USER.equalsIgnoreCase(type)) {
            authenticateUser(request);
        } else if (SERVICE.equalsIgnoreCase(type)) {
            authenticateService(request);
        }
        chain.doFilter(request, response);
    }

    private static void authenticateUser(HttpServletRequest request) {
        String userId = request.getHeader("X-User-Id");
        if (!isUuid(userId) || hasHeader(request, "X-Service-Id") || hasHeader(request, "X-Service-Scopes")
                || hasHeader(request, "X-Delegated-User")) {
            return;
        }
        roles(request.getHeader("X-User-Roles")).ifPresent(authorities -> {
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    UUID.fromString(userId), null, authorities));
        });
    }

    private static void authenticateService(HttpServletRequest request) {
        String serviceId = request.getHeader("X-Service-Id");
        String scopes = request.getHeader("X-Service-Scopes");
        if (!StringUtils.hasText(serviceId) || !StringUtils.hasText(scopes) || hasHeader(request, "X-User-Id")
                || hasHeader(request, "X-User-Roles")
                || hasHeader(request, "X-Delegated-User")) {
            return;
        }
        ServiceIdentity principal = new ServiceIdentity(serviceId.trim(), scopes.trim());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    private static Optional<List<SimpleGrantedAuthority>> roles(String header) {
        if (header == null) {
            return Optional.of(List.of());
        }
        String[] values = header.split(",", -1);
        if (Arrays.stream(values).anyMatch(role -> !StringUtils.hasText(role))) {
            return Optional.empty();
        }
        return Optional.of(Arrays.stream(values)
                .map(String::trim)
                .map(role -> new SimpleGrantedAuthority(role.startsWith(ROLE_PREFIX) ? role : ROLE_PREFIX + role))
                .toList());
    }

    private static boolean hasHeader(HttpServletRequest request, String name) {
        return request.getHeader(name) != null;
    }

    private static boolean isUuid(String value) {
        try {
            return value != null && UUID.fromString(value) != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
