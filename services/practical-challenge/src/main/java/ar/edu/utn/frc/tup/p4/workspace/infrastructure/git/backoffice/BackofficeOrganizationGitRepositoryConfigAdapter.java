package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.backoffice;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.OrganizationTemplateGitProperties;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;

/**
 * Reads the institutional template Git configuration from Backoffice through the
 * API Gateway, using this service's own client-credentials token with the
 * configured audience and scope. The request carries the organization in the
 * mandatory {@code organization_id} query parameter; the response must echo the
 * same {@code organization_id} or it is rejected. A {@code 200} maps the
 * configuration, a {@code 404} answers not configured, a {@code 409} answers
 * inoperable and a timeout, transport error, malformed payload or {@code 5xx}
 * answers unavailable.
 *
 * <p>It holds no cache and never returns a previously resolved configuration:
 * an explicit {@code 409} is a definite answer even after a successful read. It
 * never logs authorization headers or tokens, and the resolved configuration
 * carries no credentials.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class BackofficeOrganizationGitRepositoryConfigAdapter implements OrganizationGitRepositoryConfigPort {

    /** Provider supported by the template provisioning; only GitHub is implemented. */
    private static final GitProviderType SUPPORTED_PROVIDER = GitProviderType.GITHUB;

    /** Query parameter that carries the requested institutional organization. */
    private static final String ORGANIZATION_PARAM = "organization_id";

    /** Message of a malformed or incomplete Backoffice answer. */
    private static final String MALFORMED_MESSAGE =
            "Backoffice returned an incomplete or malformed organization Git repository configuration";

    /** Message of a Backoffice answer that is not operable by this service. */
    private static final String INOPERABLE_MESSAGE =
            "The organization Git repository integration exists but is not operable";

    /** Message of an unavailable Backoffice dependency. */
    private static final String UNAVAILABLE_MESSAGE =
            "The Backoffice organization Git repository configuration is unavailable";

    /** Message of a missing organization integration. */
    private static final String NOT_CONFIGURED_MESSAGE =
            "There is no Git repository integration configured for the organization in Backoffice";

    /** Message of a response that belongs to another organization. */
    private static final String FOREIGN_MESSAGE =
            "Backoffice returned a Git repository configuration of another organization";

    /** Gateway client pointed exclusively at the platform Gateway. */
    private final RestClient http;

    /** Cached client-credentials tokens, keyed by audience and scope. */
    private final ServiceTokenClient tokens;

    /** Endpoint and token selectors of the organization repository integration. */
    private final OrganizationTemplateGitProperties properties;

    /**
     * Creates the authenticated Gateway adapter.
     * @param gatewayRestClient client pointed exclusively at the Gateway
     * @param tokenClient service token provider
     * @param gitProperties organization template Git configuration
     */
    public BackofficeOrganizationGitRepositoryConfigAdapter(@Qualifier("gatewayRestClient") RestClient gatewayRestClient,
            ServiceTokenClient tokenClient, OrganizationTemplateGitProperties gitProperties) {
        this.http = gatewayRestClient;
        this.tokens = tokenClient;
        this.properties = gitProperties;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OrganizationGitRepositoryConfig resolve(UUID organizationId) {
        if (organizationId == null) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE);
        }
        OrganizationTemplateGitProperties.OrganizationRepository endpoint = properties.getOrganizationRepository();
        requireConfiguredEndpoint(endpoint);
        try {
            return read(endpoint.getPath(), organizationId,
                    tokens.token(endpoint.getAudience(), endpoint.getScope(), organizationId));
        } catch (RestClientResponseException responseFailure) {
            throw translate(responseFailure, endpoint, organizationId);
        } catch (ResourceAccessException unavailable) {
            throw new OrganizationGitRepositoryUnavailableException(UNAVAILABLE_MESSAGE, unavailable);
        } catch (RestClientException | IllegalArgumentException | IllegalStateException malformed) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE, malformed);
        }
    }

    /**
     * Fails closed when the deployment did not configure the endpoint or its
     * service-token selectors, instead of calling the Gateway with a blank
     * audience or scope.
     * @param endpoint the integration endpoint properties
     */
    private static void requireConfiguredEndpoint(OrganizationTemplateGitProperties.OrganizationRepository endpoint) {
        if (endpoint == null || isBlank(endpoint.getPath()) || isBlank(endpoint.getAudience())
                || isBlank(endpoint.getScope())) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE);
        }
    }

    /**
     * Translates a non-2xx answer into the matching domain exception and
     * invalidates the rejected token when Backoffice refuses authorization.
     * @param failure the failed response
     * @param endpoint the integration endpoint that was called
     * @param organizationId the persisted owner of the request
     * @return the exception to throw; never {@code null}
     */
    private WorkspaceException translate(RestClientResponseException failure,
            OrganizationTemplateGitProperties.OrganizationRepository endpoint, UUID organizationId) {
        int status = failure.getStatusCode().value();
        if (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
            tokens.invalidate(endpoint.getAudience(), endpoint.getScope(), organizationId);
            return new OrganizationGitRepositoryUnavailableException(UNAVAILABLE_MESSAGE, failure);
        }
        if (status == HttpStatus.NOT_FOUND.value()) {
            return new OrganizationGitRepositoryNotConfiguredException(NOT_CONFIGURED_MESSAGE, failure);
        }
        if (status == HttpStatus.CONFLICT.value()) {
            return new OrganizationGitRepositoryInoperableException(INOPERABLE_MESSAGE, failure);
        }
        return new OrganizationGitRepositoryUnavailableException(UNAVAILABLE_MESSAGE, failure);
    }

    /**
     * Performs the single GET with the mandatory organization query and maps the
     * exact wire contract, rejecting a response of another organization.
     * @param path gateway path of the endpoint
     * @param organizationId requested institutional organization
     * @param token bearer token for the Backoffice audience and scope
     * @return the mapped configuration of the requested organization
     */
    private OrganizationGitRepositoryConfig read(String path, UUID organizationId, String token) {
        String uri = UriComponentsBuilder.fromUriString(path)
                .queryParam(ORGANIZATION_PARAM, organizationId)
                .build()
                .toUriString();
        OrganizationRepositoryResponse response = http.get()
                .uri(uri)
                .headers(headers -> headers.setBearerAuth(token))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(OrganizationRepositoryResponse.class);
        if (response == null || response.organizationId() == null
                || !organizationId.equals(response.organizationId())) {
            throw new OrganizationGitRepositoryUnavailableException(FOREIGN_MESSAGE);
        }
        if (isBlank(response.provider()) || isBlank(response.organization())
                || isBlank(response.apiBaseUrl()) || response.installationId() == null
                || response.installationId() <= 0) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE);
        }
        URI apiBaseUrl;
        try {
            apiBaseUrl = URI.create(response.apiBaseUrl());
        } catch (IllegalArgumentException malformedUrl) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE, malformedUrl);
        }
        if (!apiBaseUrl.isAbsolute() || apiBaseUrl.getHost() == null
                || !("http".equalsIgnoreCase(apiBaseUrl.getScheme())
                || "https".equalsIgnoreCase(apiBaseUrl.getScheme()))) {
            throw new OrganizationGitRepositoryUnavailableException(MALFORMED_MESSAGE);
        }
        return new OrganizationGitRepositoryConfig(provider(response.provider()), response.organization(),
                apiBaseUrl, response.installationId());
    }

    /**
     * Resolves the provider, failing closed when it is not the supported one.
     * @param providerName provider name of the wire response
     * @return the supported provider
     */
    private static GitProviderType provider(String providerName) {
        GitProviderType provider;
        try {
            provider = GitProviderType.valueOf(providerName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unsupportedProvider) {
            throw new OrganizationGitRepositoryInoperableException(INOPERABLE_MESSAGE, unsupportedProvider);
        }
        if (provider != SUPPORTED_PROVIDER) {
            throw new OrganizationGitRepositoryInoperableException(INOPERABLE_MESSAGE);
        }
        return provider;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record OrganizationRepositoryResponse(String provider, String organization,
            @JsonProperty("organization_id") UUID organizationId,
            @JsonProperty("api_base_url") String apiBaseUrl,
            @JsonProperty("installation_id") Long installationId) { }
}
