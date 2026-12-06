package ar.edu.utn.frc.tup.p4.community.shared.security;

/**
 * Gateway header contract, copied verbatim. This service does not invent these
 * names: it receives them. There is no aggregate list because the micro never
 * removes headers (the gateway does).
 */
public final class IdentityHeaders {

    /** Kind of caller: {@code user} or {@code service}. */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /** Id of the authenticated person. */
    public static final String USER_ID = "X-User-Id";

    /** Id of the person's selected organization. */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /** Comma-separated roles of the authenticated person. */
    public static final String USER_ROLES = "X-User-Roles";

    /** Id of the calling service. */
    public static final String SERVICE_ID = "X-Service-Id";

    /** Comma-separated scopes of the calling service ({@code MS} marks a service). */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /** Correlation id propagated by the gateway. */
    public static final String REQUEST_ID = "X-Request-Id";

    private IdentityHeaders() {
    }
}
