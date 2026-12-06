package com.utn.tpi.roadmap.clients.auth;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Port adapter over the platform's shared service-token provider.
 * Every token is requested for the organization bound to the request, event
 * or job, never from a body, a slug or a default. Without one the token is
 * unavailable, so the caller degrades instead of calling without a tenant.
 */
@Component
public final class OrganizationServiceTokenProvider implements TechnicalTokenProvider {

    /** Shared provider: caches per audience, scopes, delegated user and organization. */
    private final ServiceTokenProvider tokens;

    /**
     * Creates the adapter.
     * @param sharedProvider shared provider, see {@link ServiceTokenConfig}
     */
    public OrganizationServiceTokenProvider(ServiceTokenProvider sharedProvider) {
        this.tokens = sharedProvider;
    }

    @Override
    public String accessToken(TechnicalTokenTarget target) {
        UUID organizationId = OrganizationContext.current().orElseThrow(
                () -> new TechnicalTokenUnavailableException("Organization context is required for a service token"));
        List<String> scopes = Arrays.stream(target.scope().split("\\s+")).filter(scope -> !scope.isBlank()).toList();
        try {
            return tokens.token(target.audience(), scopes, null, organizationId);
        } catch (ServiceTokenUnavailableException | IllegalArgumentException exception) {
            throw new TechnicalTokenUnavailableException("Service token unavailable", exception);
        }
    }
}
