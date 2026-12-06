package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Adapts the shared service-token provider to the outbound client call sites. */
@Component
public class ServiceTokenClient {

    /** Shared implementation owns exchange, cache, metrics and single-flight. */
    private final ServiceTokenProvider provider;

    /**
     * Creates the adapter over the platform provider.
     * @param serviceTokenProvider shared service-token provider
     */
    public ServiceTokenClient(ServiceTokenProvider serviceTokenProvider) {
        this.provider = serviceTokenProvider;
    }

    /**
     * Requests a token for the exact destination, scopes, actor and tenant.
     * @param audience destination service identifier
     * @param scope space or comma separated destination scopes
     * @param onBehalfOf delegated person, or {@code null} for service-only calls
     * @param organizationId owner of the persisted resource being accessed
     * @return bearer token value
     */
    public String token(String audience, String scope, UUID onBehalfOf, UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId is required for service-token calls");
        }
        return provider.token(audience, scopes(scope), onBehalfOf, organizationId);
    }

    /**
     * Requests a service-only token for a persisted tenant.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @param organizationId owner of the persisted resource being accessed
     * @return bearer token value
     */
    public String token(String audience, String scope, UUID organizationId) {
        return token(audience, scope, null, organizationId);
    }

    /** Uses the trusted tenant header for request-bound calls without a row.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @return bearer token value
     */
    public String token(String audience, String scope) {
        return token(audience, scope, null, currentOrganization());
    }

    /**
     * Peer-call alias that retains the owner in the shared provider cache key.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @param organizationId owner of the persisted resource being accessed
     * @return bearer token value
     */
    public String tokenForGatewayPeer(String audience, String scope, UUID organizationId) {
        return token(audience, scope, null, organizationId);
    }

    /** Uses the trusted tenant header for request-bound peer calls.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @return bearer token value
     */
    public String tokenForGatewayPeer(String audience, String scope) {
        return tokenForGatewayPeer(audience, scope, currentOrganization());
    }

    /** Requests a token for a documented service-orgless route.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @return bearer token value
     */
    public String tokenForServiceOrgless(String audience, String scope) {
        return provider.token(audience, scopes(scope), null, null);
    }

    /**
     * Evicts the exact token used by a service-only call after a {@code 401}.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @param organizationId owner of the persisted resource
     */
    public void invalidate(String audience, String scope, UUID organizationId) {
        invalidate(audience, scope, null, organizationId);
    }

    /**
     * Evicts the exact delegated token after a {@code 401}.
     * @param audience destination service identifier
     * @param scope required destination scopes
     * @param onBehalfOf delegated person, or {@code null} for service-only calls
     * @param organizationId owner of the persisted resource
     */
    public void invalidate(String audience, String scope, UUID onBehalfOf, UUID organizationId) {
        if (provider instanceof ServiceTokenInvalidator invalidator) {
            invalidator.invalidate(audience, scopes(scope), onBehalfOf, organizationId);
        }
    }

    private static UUID currentOrganization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String header = attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID);
            try {
                return UUID.fromString(header);
            } catch (IllegalArgumentException | NullPointerException invalidHeader) {
                throw new IllegalStateException("A valid X-Organization-Id is required for service-token calls",
                        invalidHeader);
            }
        }
        throw new IllegalStateException("An organization owner is required for service-token calls");
    }

    private static List<String> scopes(String scope) {
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException("service-token scope is required");
        }
        return Arrays.stream(scope.trim().split("[\\s,]+"))
                .filter(value -> !value.isBlank())
                .toList();
    }
}
