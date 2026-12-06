package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Resolves the authoritative professor Git author through the Users gateway
 * contract.
 */
public final class HttpUsersProfessorIdentityProvider implements ProfessorIdentityProvider {

    /** Users service token audience. */
    private static final String AUDIENCE = "users-service";

    /** Scope needed to read the professor Git author contract. */
    private static final String SCOPES = "users.git-author.read";

    /** Gateway HTTP client. */
    private final RestClient http;

    /** Service token client. */
    private final ServiceTokenClient tokens;

    /** Gateway location. */
    private final ServiceClientProperties properties;

    /**
     * Creates the Users professor identity adapter.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient service token provider
     * @param gatewayProperties gateway configuration
     */
    public HttpUsersProfessorIdentityProvider(@Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient serviceTokenClient, ServiceClientProperties gatewayProperties) {
        this.http = gatewayClient;
        this.tokens = serviceTokenClient;
        this.properties = gatewayProperties;
    }

    @Override
    public ProfessorIdentity professorIdentityFor(String professorId) {
        return professorIdentityFor(professorId, currentOrganization());
    }

    @Override
    public ProfessorIdentity professorIdentityFor(String professorId, java.util.UUID organizationId) {
        try {
            String token = tokens.tokenForGatewayPeer(AUDIENCE, SCOPES, organizationId);
            String requestId = requestId();
            GitAuthorResponse response = http.get()
                    .uri(properties.gatewayUrl()
                            + "/api/users/profile/{professorId}/git-author?organization_id={organizationId}",
                            professorId, organizationId)
                    .header("Authorization", "Bearer " + token)
                    .header(IdentityHeaders.REQUEST_ID, requestId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(GitAuthorResponse.class);
            if (response == null || response.userId() == null || !professorId.equals(response.userId())) {
                throw new ProfessorIdentityUnavailableException("The Users professor Git author identity is unavailable");
            }
            return new ProfessorIdentity(response.githubUsername(), response.authorEmail());
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || failure.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                tokens.invalidate(AUDIENCE, SCOPES, organizationId);
            }
            throw new ProfessorIdentityUnavailableException(
                    "The Users professor identity is unavailable", failure);
        } catch (RestClientException | IllegalArgumentException | IllegalStateException failure) {
            throw new ProfessorIdentityUnavailableException(
                    "The Users professor identity is unavailable", failure);
        }
    }

    private static String requestId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String requestId = attributes.getRequest().getHeader(IdentityHeaders.REQUEST_ID);
            if (requestId != null && !requestId.isBlank()) {
                return requestId;
            }
        }
        return java.util.UUID.randomUUID().toString();
    }

    private static java.util.UUID currentOrganization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            try {
                return java.util.UUID.fromString(attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID));
            } catch (IllegalArgumentException | NullPointerException invalid) {
                throw new IllegalStateException("A valid X-Organization-Id is required for Users calls", invalid);
            }
        }
        throw new IllegalStateException("An organization is required for Users calls");
    }

    private record GitAuthorResponse(@JsonProperty("user_id") String userId,
            @JsonProperty("github_username") String githubUsername,
            @JsonProperty("author_email") String authorEmail) { }
}
