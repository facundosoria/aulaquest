package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessToken;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenIssuerPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.util.List;

/** Requests attempt-scoped credentials from Users through the API Gateway. */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false")
public final class HttpUsersAssessmentAccessTokenAdapter implements AssessmentAccessTokenIssuerPort {

    /** Users service audience for the service token authenticating this request. */
    private static final String USERS_SERVICE_AUDIENCE = "users-service";

    /** Scope required to issue an assessment credential. */
    private static final String ISSUE_SCOPE = "users.assessment.issue";

    /** Target service the assessment token is intended for. */
    private static final String ASSESSMENT_AUDIENCE = "practical-challenge-service";

    /** Scopes the practical challenge desktop needs for the assessment service. */
    private static final List<String> ASSESSMENT_SCOPES = List.of(
            "assessment.ingest", "assessment.git", "assessment.ai", "assessment.submit");

    /** Users assessment-token endpoint exposed through the Gateway. */
    private static final String ISSUE_PATH = "/api/users/auth/assessment-tokens";

    /** Client routed through the API Gateway. */
    private final RestClient http;

    /** Cached service-token provider. */
    private final ServiceTokenClient serviceTokens;

    /** Gateway URL and service identity. */
    private final ServiceClientProperties properties;

    /** Persisted tenant owner of the attempt receiving the credential. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Creates the HTTP adapter.
     * @param gatewayClient client routed through the API Gateway
     * @param tokenClient cached service-token provider
     * @param gatewayProperties Gateway URL and service identity
     * @param organizationLookup persisted attempt owner
     */
    public HttpUsersAssessmentAccessTokenAdapter(@Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient tokenClient, ServiceClientProperties gatewayProperties,
            PersistedOrganizationLookup organizationLookup) {
        this.http = gatewayClient;
        this.serviceTokens = tokenClient;
        this.properties = gatewayProperties;
        this.organizations = organizationLookup;
    }

    @Override
    public AssessmentAccessToken issue(String studentId, String attemptId, Instant expiresAt) {
        java.util.UUID organizationId = organizations.ofAttempt(attemptId).orElseThrow(() ->
                AssessmentUnavailableException.because("The attempt organization could not be confirmed"));
        try {
            String serviceToken = serviceTokens.tokenForGatewayPeer(USERS_SERVICE_AUDIENCE, ISSUE_SCOPE,
                    organizationId);
            AssessmentTokenResponse response = http.post()
                    .uri(properties.gatewayUrl() + ISSUE_PATH + "?organization_id={organizationId}", organizationId)
                    .header("Authorization", "Bearer " + serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new AssessmentTokenRequest(studentId, attemptId, expiresAt,
                            ASSESSMENT_AUDIENCE, ASSESSMENT_SCOPES))
                    .retrieve()
                    .body(AssessmentTokenResponse.class);
            if (response == null || response.accessToken() == null || response.accessToken().isBlank()
                    || response.tokenType() == null || response.expiresAt() == null
                    || response.expiresAt().isAfter(expiresAt)
                    || response.jti() == null || response.jti().isBlank()) {
                throw AssessmentUnavailableException.because("Users did not return a usable assessment token");
            }
            return new AssessmentAccessToken(response.accessToken(), response.tokenType(), response.expiresAt(),
                    response.jti());
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || failure.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                serviceTokens.invalidate(USERS_SERVICE_AUDIENCE, ISSUE_SCOPE, organizationId);
            }
            throw AssessmentUnavailableException.because("Users could not issue an assessment token", failure);
        } catch (RestClientException | IllegalStateException failure) {
            throw AssessmentUnavailableException.because("Users could not issue an assessment token", failure);
        }
    }

    /** Users issue request with the owned snake_case JSON contract.
     * @param studentId owner of the attempt
     * @param attemptId attempt bound to the issued token
     * @param expiresAt requested token expiry limit
     * @param audience target audience of the issued token
     * @param scopes permissions granted to the issued token
     */
    private record AssessmentTokenRequest(@JsonProperty("student_id") String studentId,
            @JsonProperty("attempt_id") String attemptId, @JsonProperty("expires_at") Instant expiresAt,
            @JsonProperty("audience") String audience, @JsonProperty("scopes") List<String> scopes) {
    }

    /** Users issue response with the owned snake_case JSON contract.
     * @param accessToken issued token value
     * @param tokenType token scheme
     * @param expiresAt token expiry
     * @param jti token identifier
     */
    private record AssessmentTokenResponse(@JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType, @JsonProperty("expires_at") Instant expiresAt,
            @JsonProperty("jti") String jti) {

        @Override
        public String toString() {
            return "AssessmentTokenResponse[tokenType=" + tokenType + ", expiresAt=" + expiresAt + ", jti=" + jti
                    + "]";
        }
    }
}
