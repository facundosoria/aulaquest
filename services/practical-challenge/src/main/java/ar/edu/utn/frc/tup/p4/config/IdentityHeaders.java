package ar.edu.utn.frc.tup.p4.config;

/**
 * Gateway header contract, copied as-is. A target microservice does
 * not invent these names: it receives them. The service relies on the
 * gateway removing client supplied identity headers at the trust boundary.
 */
public final class IdentityHeaders {

    /**
     * Principal type: user or service.
     */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /**
     * Id of the authenticated end user.
     */
    public static final String USER_ID = "X-User-Id";

    /** Organization of the authenticated person, reserved and injected by the gateway. */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /**
     * End-user roles, comma separated.
     */
    public static final String USER_ROLES = "X-User-Roles";

    /**
     * serviceId of the calling microservice.
     */
    public static final String SERVICE_ID = "X-Service-Id";

    /**
     * Service scopes, comma separated.
     */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /**
     * Request correlation id.
     */
    public static final String REQUEST_ID = "X-Request-Id";

    /** Assessment attempt id validated by the gateway. */
    public static final String ATTEMPT_ID = "X-Attempt-Id";

    /** Scopes of an assessment principal validated by the gateway. */
    public static final String ASSESSMENT_SCOPES = "X-Assessment-Scopes";

    private IdentityHeaders() {
    }
}
