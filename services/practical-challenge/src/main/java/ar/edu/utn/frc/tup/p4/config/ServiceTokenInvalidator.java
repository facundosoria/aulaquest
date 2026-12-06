package ar.edu.utn.frc.tup.p4.config;

import java.util.Collection;
import java.util.UUID;

/** Host-owned eviction of one exact service-token identity. */
public interface ServiceTokenInvalidator {

    /**
     * Evicts the cached token of the exact destination, scopes, actor and tenant.
     * @param audience destination service identifier
     * @param scopes required destination scopes
     * @param onBehalfOf delegated person, or {@code null} for service-only tokens
     * @param organizationId owner, or {@code null} only for an explicit orgless call
     */
    void invalidate(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId);
}
