package com.utn.socialnotifications.chat.retention.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * HTTP implementation of {@link GlobalParameterClient}: reads the effective value of a parameter for one
 * organization from Backoffice through the API Gateway (HU 5/2 - T02, NOT-003).
 *
 * <p>The request carries a service token issued for that organization; the {@code organization_id}
 * query parameter is only an assertion that Backoffice compares with the organization of the token.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpGlobalParameterClient implements GlobalParameterClient {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpGlobalParameterClient.class);

    /** Target endpoint for backoffice parameters. */
    private final String endpoint;

    /** Target service audience for M2M tokens. */
    private final String audience;

    /** Target scope for parameter retrieval. */
    private final String scope;

    /** RestTemplate for outgoing HTTP requests. */
    private final RestTemplate restTemplate;

    /** Shared token provider for M2M authentication. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Autowired constructor.
     *
     * @param endpointUrl target URL of the parameters endpoint.
     * @param targetAudience audience for M2M service token.
     * @param targetScope scope for parameter reading.
     * @param timeoutMs connection and read timeout in milliseconds.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider service token provider.
     */
    @Autowired
    public HttpGlobalParameterClient(
            @Value("${app.chat.retention.parameters.endpoint:${app.gateway-url}/api/backoffice/parameters}")
            final String endpointUrl,
            @Value("${app.chat.retention.parameters.audience:backoffice-service}")
            final String targetAudience,
            @Value("${app.chat.retention.parameters.scope:backoffice.parameters.read}")
            final String targetScope,
            @Value("${app.chat.retention.parameters.timeout-ms:1500}")
            final long timeoutMs,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this(endpointUrl, targetAudience, targetScope,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                provider);
    }

    /**
     * Testing constructor allowing custom RestTemplate and token provider injection.
     *
     * @param endpointUrl target URL of the parameters endpoint.
     * @param targetAudience audience for M2M service token.
     * @param targetScope scope for parameter reading.
     * @param template configured rest template.
     * @param provider service token provider.
     */
    HttpGlobalParameterClient(final String endpointUrl,
                              final String targetAudience,
                              final String targetScope,
                              final RestTemplate template,
                              final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(endpointUrl, "endpointUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.scope = Objects.requireNonNull(targetScope, "targetScope must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public Optional<GlobalParameterResponse> getParameter(final String parameterKey, final UUID organizationId) {
        Objects.requireNonNull(parameterKey, "parameterKey must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");

        final String token;
        try {
            token = tokenProvider.token(audience, List.of(scope), null, organizationId);
        } catch (ServiceTokenUnavailableException unavailable) {
            LOGGER.error("Failed to acquire M2M service token (audience='{}', scope='{}') for organization {} "
                    + "while fetching parameter '{}': {}", audience, scope, organizationId, parameterKey,
                    unavailable.getMessage(), unavailable);
            return Optional.empty();
        }

        final String separator = endpoint.endsWith("/") ? "" : "/";
        final String url = endpoint + separator + parameterKey + "/effective?organization_id=" + organizationId;

        try {
            final HttpHeaders headers = new HttpHeaders();
            headers.setAccept(List.of(MediaType.APPLICATION_JSON));
            headers.setBearerAuth(token);

            final ResponseEntity<GlobalParameterResponse> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), GlobalParameterResponse.class);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return Optional.of(response.getBody());
            }
            LOGGER.warn("Unexpected response while fetching parameter '{}' of organization {} from {}: status={}",
                    parameterKey, organizationId, endpoint, response.getStatusCode());
            return Optional.empty();
        } catch (HttpStatusCodeException ex) {
            LOGGER.error("Backoffice parameters endpoint answered HTTP {} while fetching parameter '{}' "
                    + "of organization {} from {}: body={}", ex.getStatusCode(), parameterKey,
                    organizationId, endpoint, ex.getResponseBodyAsString(), ex);
            return Optional.empty();
        } catch (ResourceAccessException ex) {
            LOGGER.error("Connectivity failure or timeout communicating with Backoffice at {} "
                    + "for parameter '{}' of organization {}: {}", endpoint, parameterKey, organizationId,
                    ex.getMessage(), ex);
            return Optional.empty();
        } catch (RestClientException ex) {
            LOGGER.error("Failed to fetch parameter '{}' of organization {} from {}: {}", parameterKey,
                    organizationId, endpoint, ex.getMessage(), ex);
            return Optional.empty();
        }
    }

    /**
     * Target endpoint configured for parameters.
     *
     * @return endpoint URL.
     */
    String endpoint() {
        return endpoint;
    }

    /**
     * Target audience configured for M2M tokens.
     *
     * @return audience.
     */
    String audience() {
        return audience;
    }

    /**
     * Target scope configured for parameter reading.
     *
     * @return scope.
     */
    String scope() {
        return scope;
    }
}
