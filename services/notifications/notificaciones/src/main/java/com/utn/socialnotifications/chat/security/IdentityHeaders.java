package com.utn.socialnotifications.chat.security;

/**
 * Header names the gateway uses to carry the caller's identity.
 *
 * <p>The module never validates a JWT. The gateway strips these
 * headers from every incoming request and re-injects only what it
 * derived from a token it validated, which is what makes them
 * trustworthy here. Only the ones the module reads are declared.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class IdentityHeaders {

    /** Tells a call made for a person from a service-to-service one. */
    public static final String PRINCIPAL_TYPE =
            com.utn.socialnotifications.common.security.IdentityHeaders.PRINCIPAL_TYPE;

    /** Identifier of the person the call is made for. */
    public static final String USER_ID = com.utn.socialnotifications.common.security.IdentityHeaders.USER_ID;

    /** Organization context the gateway validates and injects; same header as the rest of the service. */
    public static final String ORGANIZATION_ID =
            com.utn.socialnotifications.common.security.IdentityHeaders.ORGANIZATION_ID;

    /** Comma-separated roles granted to the caller. */
    public static final String USER_ROLES = com.utn.socialnotifications.common.security.IdentityHeaders.USER_ROLES;

    /** Value of {@link #PRINCIPAL_TYPE} for a person. */
    public static final String USER_PRINCIPAL_TYPE = "user";

    private IdentityHeaders() {
    }
}
