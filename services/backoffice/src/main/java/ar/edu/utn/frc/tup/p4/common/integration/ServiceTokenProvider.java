package ar.edu.utn.frc.tup.p4.common.integration;

import java.util.UUID;

/**
 * Supplies the Backoffice's own client_credentials token to call a peer
 * service through the Gateway. The caller's identity is never forwarded.
 */
public interface ServiceTokenProvider {

    /**
     * Returns a valid access token for the destination and operation.
     *
     * @param audience peer service identifier
     * @param scope operation the token allows
     * @return the raw access token, without the Bearer prefix
     */
    String tokenFor(String audience, String scope);

    /**
     * Returns a token carrying an optional signed actor claim.
     *
     * @param audience service the token is issued for
     * @param scope operation the token allows
     * @param onBehalfOf optional signed actor identifier
     * @return the raw access token, without the Bearer prefix
     */
    default String tokenFor(String audience, String scope, String onBehalfOf) {
        return tokenFor(audience, scope);
    }

    /**
     * Returns a token that asserts an organization (organization_id of the
     * token request), so the peer sees it as the context of the call.
     * @param audience service the token is issued for
     * @param scope operation the token allows
     * @param organizationId organization the token asserts
     * @return the raw access token, without the Bearer prefix
     */
    default String tokenForOrganization(String audience, String scope, UUID organizationId) {
        throw new UnsupportedOperationException("This provider cannot assert an organization");
    }

    /**
     * Drops the cached token of an organization so the next call renews it.
     *
     * @param audience service the token was issued for
     * @param scope operation the token allows
     * @param organizationId organization the token asserts
     */
    default void invalidateForOrganization(String audience, String scope, UUID organizationId) {
        throw new UnsupportedOperationException("This provider cannot assert an organization");
    }

    /**
     * Drops the cached token so the next call requests a new one.
     *
     * @param audience peer service identifier
     * @param scope operation the token allows
     */
    void invalidate(String audience, String scope);

    /**
     * Invalidates the cache entry for the actor-specific token.
     *
     * @param audience service the token was issued for
     * @param scope operation the token allows
     * @param onBehalfOf optional signed actor identifier
     */
    default void invalidate(String audience, String scope, String onBehalfOf) {
        invalidate(audience, scope);
    }

    /**
     * Tells whether the client id and the secret were provisioned.
     *
     * @return true when a token can be requested
     */
    boolean isProvisioned();
}
