package ar.edu.utn.frc.tup.p4.community.shared.security;

import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

/**
 * Representa la identidad y roles del usuario autenticado por el gateway.
 *
 * @param userId identificador unico del usuario
 * @param organizationId organizacion seleccionada por la persona
 * @param roles conjunto de roles asignados al usuario
 */
public record UserIdentity(UUID userId, UUID organizationId, Set<String> roles) {

    /**
     * Creates a legacy identity without organization context.
     * @param pUserId user identifier
     * @param pRoles assigned roles
     */
    public UserIdentity(final UUID pUserId, final Set<String> pRoles) {
        this(pUserId, null, pRoles);
    }

    /**
     * Determina si el usuario posee un rol especifico.
     *
     * @param role nombre del rol a verificar
     * @return true si el conjunto contiene el rol
     */
    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }

    /**
     * Verifica si el usuario posee privilegios de administracion o docencia.
     *
     * @return true si es ADMIN, PROFESSOR o GESTOR
     */
    public boolean isStaffOrAdmin() {
        return hasRole("ADMIN") || hasRole("PROFESSOR") || hasRole("GESTOR")
                || hasRole("PROFESSOR_READ_ONLY");
    }

    /**
     * Verifica si el gateway otorgo un rol global que omite membresia.
     * Solo ADMIN y GESTOR: PROFESSOR y PROFESSOR_READ_ONLY son roles
     * de la cohorte (ARQUITECTURA.md 6.1).
     *
     * @return true para ADMIN o GESTOR de plataforma
     */
    public boolean bypassesCohortMembership() {
        return hasRole("ADMIN") || hasRole("GESTOR");
    }

    /**
     * Devuelve una identidad enriquecida con el rol efectivo de cohorte.
     *
     * @param role rol devuelto por tpi-course
     * @return identidad con el rol agregado
     */
    public UserIdentity withRole(String role) {
        Set<String> effectiveRoles = new HashSet<>(roles == null ? Set.of() : roles);
        if (role != null && !role.isBlank()) {
            effectiveRoles.add(role);
        }
        return new UserIdentity(userId, organizationId, Set.copyOf(effectiveRoles));
    }

    /**
     * Construye un UserIdentity a partir del principal provisto por el gateway.
     *
     * @param principal identidad extraida de la autenticacion del gateway
     * @return instancia de UserIdentity equivalente o null si es nulo
     */
    public static UserIdentity from(GatewayPrincipal principal) {
        if (principal == null) {
            return null;
        }
        return new UserIdentity(principal.userId(), principal.organizationId(), principal.roles());
    }
}
