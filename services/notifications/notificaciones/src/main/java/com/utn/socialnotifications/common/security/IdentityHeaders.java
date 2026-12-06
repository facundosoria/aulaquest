package com.utn.socialnotifications.common.security;

/**
 * Header names the gateway uses to carry caller identity to this service.
 */
public final class IdentityHeaders {

    /** Discriminates between a service-to-service call and a user call. */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /** Identifier of the calling microservice. */
    public static final String SERVICE_ID = "X-Service-Id";

    /** Comma-separated scopes granted to the calling microservice. */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /** Identifier of the end user on whose behalf the request is made. */
    public static final String USER_ID = "X-User-Id";

    /** Organization context validated and injected by the gateway. */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /** Comma-separated roles granted to the end user, derived from the JWT. */
    public static final String USER_ROLES = "X-User-Roles";

    private IdentityHeaders() {
    }
}
