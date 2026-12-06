package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Revokes Users assessment credentials through the API Gateway. */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false")
public final class HttpUsersAssessmentAccessTokenRevoker implements AssessmentAccessTokenRevokerPort {

    /** Users service audience for the service token authenticating this request. */
    private static final String USERS_SERVICE_AUDIENCE = "users-service";

    /** Scope required to revoke an assessment credential. */
    private static final String ISSUE_SCOPE = "users.assessment.issue";

    /** Users assessment-token endpoint exposed through the Gateway. */
    private static final String TOKEN_PATH = "/api/users/auth/assessment-tokens/";

    /** Client routed through the API Gateway. */
    private final RestClient http;

    /** Cached service-token provider. */
    private final ServiceTokenClient serviceTokens;

    /** Gateway URL and service identity. */
    private final ServiceClientProperties properties;

    /** Persisted tenant owner of the attempt whose credential is revoked. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Creates the HTTP adapter.
     * @param gatewayClient client routed through the API Gateway
     * @param tokenClient cached service-token provider
     * @param gatewayProperties Gateway URL and service identity
     * @param organizationLookup persisted attempt owner
     */
    public HttpUsersAssessmentAccessTokenRevoker(@Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient tokenClient, ServiceClientProperties gatewayProperties,
            PersistedOrganizationLookup organizationLookup) {
        this.http = gatewayClient;
        this.serviceTokens = tokenClient;
        this.properties = gatewayProperties;
        this.organizations = organizationLookup;
    }

    @Override
    public void revoke(String attemptId) {
        java.util.UUID organizationId = organizations.ofAttempt(attemptId).orElseThrow(() ->
                new IllegalStateException("The attempt organization could not be confirmed"));
        String serviceToken = serviceTokens.tokenForGatewayPeer(USERS_SERVICE_AUDIENCE, ISSUE_SCOPE, organizationId);
        try {
            http.delete()
                    .uri(properties.gatewayUrl() + TOKEN_PATH + attemptId + "?organization_id={organizationId}",
                            organizationId)
                    .header("Authorization", "Bearer " + serviceToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                // Already gone is what revoking asks for, so a repeated call succeeds.
                return;
            }
            if (failure.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || failure.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                serviceTokens.invalidate(USERS_SERVICE_AUDIENCE, ISSUE_SCOPE, organizationId);
            }
            throw failure;
        }
    }
}
