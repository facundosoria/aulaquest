package ar.edu.utn.frc.tup.p4.platform.config;

/**
 * Gateway header contract copied from the integration specification.
 * A destination microservice receives these names without redefining them.
 */
public final class IdentityHeaders {

    /** Propagated principal type: {@code user} or {@code service}. */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /** Authenticated user UUID when the principal is {@code user}. */
    public static final String USER_ID = "X-User-Id";

    /** User roles ({@code Role} enum, comma-separated). */
    public static final String USER_ROLES = "X-User-Roles";

    /** Organization UUID of a user, written by the Gateway. */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /** Authenticated service id when the principal is {@code service}. */
    public static final String SERVICE_ID = "X-Service-Id";

    /** Authenticated service scopes, comma-separated. */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /** Client id of an AI agent, set by the Gateway only from a signed agent token. */
    public static final String AGENT_CLIENT_ID = "X-Agent-Client-Id";

    /** Request correlation id propagated by the Gateway. */
    public static final String REQUEST_ID = "X-Request-Id";

    private IdentityHeaders() {
    }
}
