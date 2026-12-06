package ar.edu.utn.frc.tup.p4.configs;

/**
 * Gateway header contract, copied verbatim. A destination micro does not
 * invent these names: it receives them.
 *
 * <p>No aggregate list is needed: the micro never removes headers (the
 * gateway does), so there is no collective constant to maintain.</p>
 */
public final class IdentityHeaders {

    /**
     * Header indicating principal type: {@code user} or {@code service}.
     */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /**
     * Header containing the user UUID for human user requests.
     */
    public static final String USER_ID = "X-User-Id";

    /**
     * Header containing comma-separated roles for human users.
     */
    public static final String USER_ROLES = "X-User-Roles";

    /**
     * Header containing the service client ID for service-to-service calls.
     */
    public static final String SERVICE_ID = "X-Service-Id";

    /**
     * Header containing comma-separated scopes for service-to-service calls.
     */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /**
     * Header carrying the organization of the calling person, injected by the
     * gateway from the token claim. The gateway removes any client-supplied
     * value and sets it only for persons.
     */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /**
     * Header carrying the correlation id set by the gateway.
     */
    public static final String REQUEST_ID = "X-Request-Id";

    /**
     * Utility class: no instances.
     */
    private IdentityHeaders() {
    }
}
