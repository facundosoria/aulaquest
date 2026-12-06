package ar.edu.utn.frc.tup.p4.platform.security;

import ar.edu.utn.frc.tup.p4.shared.error.OrganizationContextMissingException;
import java.util.UUID;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;

/**
 * Usuario que hace el request, tal como lo dejó {@code GatewayIdentityFilter}.
 * Los servicios reciben esto y no el {@link Authentication} de Spring.
 * @param id identificador del usuario ({@code X-User-Id})
 * @param admin si tiene rol ADMIN
 * @param organizationId organization of the user ({@code X-Organization-Id})
 */
public record CurrentUser(UUID id, boolean admin, UUID organizationId) {

    /** Authority que Spring Security arma para el rol ADMIN del Gateway. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /**
     * Un {@code X-User-Id} que no es un UUID es credencial inválida (401).
     * Without an organization it answers the generic 404, never a default one.
     * @param authentication autenticación armada por el filtro del Gateway
     * @return el usuario actual
     */
    public static CurrentUser from(Authentication authentication) {
        UUID id;
        try {
            id = UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException e) {
            throw new BadCredentialsException("X-User-Id no es un identificador válido", e);
        }
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> ROLE_ADMIN.equals(authority.getAuthority()));
        return new CurrentUser(id, admin, organizationOf(authentication));
    }

    /**
     * Whether this user administers the given organization.
     * ADMIN never reaches across organizations.
     * @param organization organization that owns the resource
     * @return whether the user is an admin of that organization
     */
    public boolean administers(UUID organization) {
        return admin && organizationId != null && organizationId.equals(organization);
    }

    /**
     * Reads only the organization the Gateway sent for a person.
     * @param authentication autenticación armada por el filtro del Gateway
     * @return organization of the person
     */
    public static UUID organizationOf(Authentication authentication) {
        if (authentication == null || !(authentication.getDetails() instanceof GatewayPrincipal principal)
                || principal.organizationId() == null) {
            throw new OrganizationContextMissingException();
        }
        return principal.organizationId();
    }
}
