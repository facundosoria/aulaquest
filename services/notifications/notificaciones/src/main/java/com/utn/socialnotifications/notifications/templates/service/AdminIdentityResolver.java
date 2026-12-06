package com.utn.socialnotifications.notifications.templates.service;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the identifier of whoever executes an admin operation (G02-T07), used as the
 * {@code updatedByAdminId} of a template. It reads, in order: the authenticated gateway
 * principal, the {@code X-User-Id} header and the {@code X-Admin-Id} header.
 *
 * <p>This is a provisional resolution: G02-T09 replaces it with role-based authorization
 * that only accepts callers holding the ADMIN role.</p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class AdminIdentityResolver {

    /** Header carrying the end-user identifier. */
    public static final String USER_ID_HEADER = "X-User-Id";

    /** Header carrying the admin identifier used while authorization (G02-T09) is pending. */
    public static final String ADMIN_ID_HEADER = "X-Admin-Id";

    /** Identifier recorded when no caller identity is available. */
    private static final String SYSTEM = "system";

    /**
     * Resolves the executing admin identifier from the current request.
     *
     * @param request current HTTP request.
     * @return the resolved admin identifier, never blank.
     */
    public String resolve(final HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof GatewayPrincipal principal
                && principal.subjectId() != null && !principal.subjectId().isBlank()) {
            return principal.subjectId();
        }
        return firstNonBlank(request.getHeader(USER_ID_HEADER), request.getHeader(ADMIN_ID_HEADER));
    }

    /**
     * Returns the first non-blank value, or the system identifier when none is present.
     *
     * @param first first candidate.
     * @param second second candidate.
     * @return first non-blank candidate, or the system identifier.
     */
    private static String firstNonBlank(final String first, final String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return SYSTEM;
    }
}
