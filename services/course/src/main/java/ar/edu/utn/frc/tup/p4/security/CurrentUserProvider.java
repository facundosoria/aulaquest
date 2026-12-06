package ar.edu.utn.frc.tup.p4.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Provides the authenticated gateway user identifier for business operations. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class CurrentUserProvider {

    /** Prefix Spring Security uses for role authorities. */
    private static final String ROLE_PREFIX = "ROLE_";

    /**
     * Checks whether the current principal holds a platform role.
     * @param role role name without the ROLE_ prefix
     * @return true when the authenticated principal holds that role
     */
    public boolean hasRole(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        String expected = ROLE_PREFIX + role;
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> expected.equals(authority.getAuthority()));
    }

    /**
     * Checks whether the current principal holds a typed platform role.
     * @param role typed platform role
     * @return true when the authenticated principal holds that role
     */
    public boolean hasRole(PlatformRole role) {
        return role != null && hasRole(role.name());
    }

    /**
     * Checks whether the current principal holds a specific authority, such as
     * the scope granted to a service token.
     *
     * @param authority authority exact name
     * @return true when the authenticated principal holds that authority
     */
    public boolean hasAuthority(String authority) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(granted -> authority.equals(granted.getAuthority()));
    }

    /**
     * Checks if the authenticated user has ADMIN role.
     *
     * @return true if user has ADMIN role, false otherwise
     */
    public boolean isAdmin() {
        return hasRole(PlatformRole.ADMIN);
    }

    /**
     * Checks if the authenticated user has GESTOR role.
     *
     * @return true if user has GESTOR role, false otherwise
     */
    public boolean isGestor() {
        return hasRole(PlatformRole.GESTOR);
    }

    /**
     * Checks if the authenticated user has PROFESSOR role.
     *
     * @return true if user has PROFESSOR role, false otherwise
     */
    public boolean isProfessor() {
        return hasRole(PlatformRole.PROFESSOR);
    }

    /**
     * Checks if the authenticated user has either GESTOR or PROFESSOR role.
     *
     * @return true if user has GESTOR or PROFESSOR role, false otherwise
     */
    public boolean isGestorOrProfessor() {
        return isGestor() || isProfessor();
    }

    /**
     * Gets the current authenticated user identifier.
     *
     * @return authenticated user identifier
     */
    public UUID getUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated user id is invalid", exception);
        }
    }
}
