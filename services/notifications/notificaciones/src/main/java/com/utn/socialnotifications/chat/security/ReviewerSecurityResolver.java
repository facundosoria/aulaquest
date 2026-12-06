package com.utn.socialnotifications.chat.security;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Helper component resolving caller identity and evaluating reviewer permissions.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class ReviewerSecurityResolver {

    /** Standard authorization header prefix. */
    private static final String BEARER_PREFIX = "Bearer ";

    /** Role authority name for administrators. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /** Role name for administrators without prefix. */
    private static final String ADMIN = "ADMIN";

    /** Role authority name for professors. */
    private static final String ROLE_PROFESSOR = "ROLE_PROFESSOR";

    /** Role name for professors without prefix. */
    private static final String PROFESSOR = "PROFESSOR";

    /**
     * Resolves reviewer identifier from Spring Security or HTTP headers.
     *
     * @param userIdHeader raw X-User-Id header value.
     * @param authHeader raw Authorization header value.
     * @return resolved reviewer UUID.
     */
    public UUID resolveReviewerId(final String userIdHeader, final String authHeader) {
        return resolveFromSecurityContext()
                .or(() -> resolveFromUserIdHeader(userIdHeader))
                .or(() -> resolveFromAuthHeader(authHeader))
                .orElseThrow(() -> new MissingUserIdentityException("Missing or unresolvable reviewer identity"));
    }

    /**
     * Determines whether caller holds administrator authority.
     *
     * @param userRolesHeader raw X-User-Roles header value.
     * @return true if caller has administrator authority.
     */
    public boolean isAdmin(final String userRolesHeader) {
        return hasRoleInContext(ROLE_ADMIN, ADMIN) || hasRoleInHeader(userRolesHeader, ADMIN, ROLE_ADMIN);
    }

    /**
     * Determines whether caller holds professor authority.
     *
     * @param userRolesHeader raw X-User-Roles header value.
     * @return true if caller has professor authority.
     */
    public boolean isProfessor(final String userRolesHeader) {
        return hasRoleInContext(ROLE_PROFESSOR, PROFESSOR)
                || hasRoleInHeader(userRolesHeader, PROFESSOR, ROLE_PROFESSOR);
    }

    private Optional<UUID> resolveFromSecurityContext() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null) {
            return Optional.empty();
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof GatewayPrincipal gatewayPrincipal && gatewayPrincipal.subjectId() != null) {
            return tryParseUuid(gatewayPrincipal.subjectId());
        }
        if (principal instanceof String principalStr) {
            return tryParseUuid(principalStr);
        }
        return Optional.empty();
    }

    private Optional<UUID> resolveFromUserIdHeader(final String userIdHeader) {
        if (userIdHeader == null || userIdHeader.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(userIdHeader.trim()));
        } catch (IllegalArgumentException ex) {
            throw new MissingUserIdentityException("Invalid X-User-Id format.", ex);
        }
    }

    private Optional<UUID> resolveFromAuthHeader(final String authHeader) {
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            return Optional.empty();
        }
        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        return tryParseUuid(token);
    }

    private Optional<UUID> tryParseUuid(final String value) {
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    private boolean hasRoleInContext(final String roleWithPrefix, final String bareRole) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getAuthorities() == null) {
            return false;
        }
        return auth.getAuthorities().stream().anyMatch(a ->
                roleWithPrefix.equals(a.getAuthority()) || bareRole.equalsIgnoreCase(a.getAuthority()));
    }

    private boolean hasRoleInHeader(final String header, final String bareRole, final String roleWithPrefix) {
        if (header == null || header.isBlank()) {
            return false;
        }
        return Arrays.stream(header.split(","))
                .map(String::trim)
                .anyMatch(r -> bareRole.equalsIgnoreCase(r) || roleWithPrefix.equalsIgnoreCase(r));
    }
}
