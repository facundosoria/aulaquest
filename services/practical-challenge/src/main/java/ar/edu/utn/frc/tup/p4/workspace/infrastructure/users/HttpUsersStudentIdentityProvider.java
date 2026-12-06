package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Resolves the authoritative student record and verified Git commit author
 * through the gateway.
 */
@Component
@ConditionalOnProperty(prefix = "app.git", name = "identity-source", havingValue = "users", matchIfMissing = true)
public final class HttpUsersStudentIdentityProvider implements StudentIdentityProvider {

    /** Users service token audience. */
    private static final String AUDIENCE = "users-service";
    /** Scopes needed to read the authoritative attempt identity. */
    private static final String SCOPES = "users.profile.read users.legajo.read users.git-author.read";
    /** Gateway HTTP client. */
    private final RestClient http;
    /** Service token client. */
    private final ServiceTokenClient tokens;
    /** Gateway location. */
    private final ServiceClientProperties properties;

    /**
     * Creates the Users identity adapter.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient service token provider
     * @param gatewayProperties gateway configuration
     */
    public HttpUsersStudentIdentityProvider(@Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient serviceTokenClient, ServiceClientProperties gatewayProperties) {
        this.http = gatewayClient;
        this.tokens = serviceTokenClient;
        this.properties = gatewayProperties;
    }

    @Override
    public StudentIdentity studentIdentityFor(String studentId) {
        return studentIdentityFor(studentId, currentOrganization());
    }

    @Override
    public StudentIdentity studentIdentityFor(String studentId, java.util.UUID organizationId) {
        try {
            String token = tokens.tokenForGatewayPeer(AUDIENCE, SCOPES, organizationId);
            String requestId = requestId();
            ProfileResponse profile = profile(studentId, organizationId, token, requestId);
            GitAuthorResponse author = gitAuthor(studentId, organizationId, token, requestId);
            if (author == null || !studentId.equals(author.userId())) {
                throw new StudentIdentityUnavailableException("The Users Git author identity is unavailable");
            }
            return StudentIdentity.of(profile == null ? null : profile.legajo(), author.githubUsername(),
                    author.authorEmail(), null);
        } catch (org.springframework.web.client.RestClientResponseException failure) {
            if (failure.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || failure.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                tokens.invalidate(AUDIENCE, SCOPES, organizationId);
            }
            throw new StudentIdentityUnavailableException("The Users student identity is unavailable", failure);
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException
                | IllegalStateException failure) {
            throw new StudentIdentityUnavailableException("The Users student identity is unavailable", failure);
        }
    }

    private ProfileResponse profile(String studentId, java.util.UUID organizationId, String token, String requestId) {
        ProfileResponse response = http.get().uri(properties.gatewayUrl()
                        + "/api/users/profile/{studentId}?organization_id={organizationId}", studentId, organizationId)
                .header("Authorization", "Bearer " + token).header("X-Request-Id", requestId)
                .accept(MediaType.APPLICATION_JSON).retrieve().body(ProfileResponse.class);
        if (response == null || response.legajo() == null || response.legajo().isBlank()) {
            throw new StudentIdentityUnavailableException("The Users student record number is unavailable");
        }
        return response;
    }

    private GitAuthorResponse gitAuthor(String studentId, java.util.UUID organizationId, String token, String requestId) {
        GitAuthorResponse response = http.get().uri(properties.gatewayUrl()
                        + "/api/users/profile/{studentId}/git-author?organization_id={organizationId}",
                        studentId, organizationId)
                .header("Authorization", "Bearer " + token).header("X-Request-Id", requestId)
                .accept(MediaType.APPLICATION_JSON).retrieve().body(GitAuthorResponse.class);
        if (response == null || response.userId() == null) {
            throw new StudentIdentityUnavailableException("The Users Git author identity is unavailable");
        }
        return response;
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

    private record ProfileResponse(String legajo) { }

    private record GitAuthorResponse(@JsonProperty("user_id") String userId,
            @JsonProperty("github_username") String githubUsername,
            @JsonProperty("author_email") String authorEmail) { }
}
