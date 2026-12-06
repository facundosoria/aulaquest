package ar.edu.utn.frc.tup.p4.community.shared.security;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

/**
 * Caller identity propagated by the gateway; the principal of the
 * authentication. Immutable: the sets are copied defensively.
 *
 * @param type person or service
 * @param userId id of the person, null for a service
 * @param organizationId selected organization of the person, null for a service or legacy session
 * @param serviceId id of the service, null for a person
 * @param roles roles of the person as received, no ROLE_ prefix
 * @param scopes scopes of the service as received
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record GatewayPrincipal(Type type, UUID userId, UUID organizationId, String serviceId, Set<String> roles,
        Set<String> scopes) implements Principal {

    /** Kind of caller. */
    public enum Type {
        /** A person authenticated through the gateway. */
        USER,
        /** A service authenticated through the gateway. */
        SERVICE
    }

    /** Copies the sets so the record is immutable. */
    // PMD flags compact-constructor reassignments; they are the canonical idiom.
    @SuppressWarnings("PMD.UnusedAssignment")
    public GatewayPrincipal {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    /**
     * Creates the principal of a person.
     * @param userId id of the person
     * @param roles roles as received, without prefix
     * @return the principal
     */
    public static GatewayPrincipal person(final UUID userId, final Set<String> roles) {
        return person(userId, null, roles);
    }

    /**
     * Creates the principal of a person with the organization selected by the gateway.
     * @param userId id of the person
     * @param organizationId selected organization, null for legacy sessions
     * @param roles roles as received, without prefix
     * @return the principal
     */
    public static GatewayPrincipal person(final UUID userId, final UUID organizationId,
            final Set<String> roles) {
        return new GatewayPrincipal(Type.USER, userId, organizationId, null, roles, Set.of());
    }

    /**
     * Creates the principal of a service.
     * @param serviceId id of the service
     * @param scopes scopes as received
     * @return the principal
     */
    public static GatewayPrincipal service(final String serviceId, final Set<String> scopes) {
        return new GatewayPrincipal(Type.SERVICE, null, null, serviceId, Set.of(), scopes);
    }

    /**
     * Tells whether the caller is a person.
     * @return true for a person
     */
    public boolean isPerson() {
        return type == Type.USER;
    }

    /**
     * Tells whether the caller is a service.
     * @return true for a service
     */
    public boolean isService() {
        return type == Type.SERVICE;
    }

    /**
     * Name of the caller: the user id for a person, the service id for a service.
     * @return the name
     */
    @Override
    public String getName() {
        return isPerson() ? String.valueOf(userId) : serviceId;
    }
}
