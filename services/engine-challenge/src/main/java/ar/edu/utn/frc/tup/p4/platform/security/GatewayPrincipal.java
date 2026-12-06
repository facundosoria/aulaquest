package ar.edu.utn.frc.tup.p4.platform.security;

import java.util.UUID;
import org.springframework.security.core.Authentication;

/**
 * What the Gateway told us about the caller, kept as authentication details.
 *
 * @param servicePrincipal whether the caller is a service rather than a person
 * @param organizationId organization supplied by the Gateway, or null when absent
 */
public record GatewayPrincipal(boolean servicePrincipal, UUID organizationId) {

    /**
     * Method-security expression true for a person. The permission starter
     * decides for people; scopes keep deciding for services.
     */
    public static final String PERSON =
            "T(ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal).person(authentication)";

    /**
     * Method-security expression true for a service. Pair it with
     * the route's scope, so a person never passes as that service.
     */
    public static final String SERVICE =
            "T(ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal).service(authentication)";

    /** Builds the details of a person.
     * @param organizationId organization from the Gateway, or null
     * @return person details
     */
    public static GatewayPrincipal user(UUID organizationId) {
        return new GatewayPrincipal(false, organizationId);
    }

    /** Builds the details of a service.
     * @param organizationId organization from the Gateway, or null
     * @return service details
     */
    public static GatewayPrincipal service(UUID organizationId) {
        return new GatewayPrincipal(true, organizationId);
    }

    /** Builds an organization-less service principal.
     * @return service details
     */
    public static GatewayPrincipal service() {
        return service((UUID) null);
    }

    /** Whether the Gateway classified the authenticated caller as a service.
     * @param authentication current authentication
     * @return true only for a service principal
     */
    public static boolean service(Authentication authentication) {
        return authentication != null && authentication.getDetails() instanceof GatewayPrincipal principal
                && principal.servicePrincipal();
    }

    /** Whether an authenticated caller is a person, as the Gateway classified it.
     * @param authentication current authentication
     * @return true for a person, false for a service or an unknown caller
     */
    public static boolean person(Authentication authentication) {
        return authentication != null && authentication.getDetails() instanceof GatewayPrincipal principal
                && !principal.servicePrincipal();
    }
}
