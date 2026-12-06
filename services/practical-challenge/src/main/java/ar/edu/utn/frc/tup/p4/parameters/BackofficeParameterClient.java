package ar.edu.utn.frc.tup.p4.parameters;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the effective value of one dynamic parameter from Backoffice through the Gateway, using this service's
 * own client-credentials token. The organization travels signed in the token, so this client never fabricates a
 * tenant header. Every call is a fresh {@code GET}: there is no cache, no local default and no fallback to the
 * platform value. A {@code 401} refreshes only the rejected token and retries the idempotent read once; any other
 * failure, malformed answer or unusable value answers {@code 503}.
 */
@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "false", matchIfMissing = true)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class BackofficeParameterClient implements OrganizationParameterReader {

    /** Value type accepted for an integer parameter. */
    private static final String INTEGER = "INTEGER";

    /** Public detail of an unavailable parameter. */
    private static final String UNAVAILABLE_MESSAGE = "The organization parameter is not available";

    /** Gateway client pointed exclusively at the platform Gateway. */
    private final RestClient http;

    /** Service-token adapter for the Backoffice audience, scope and organization. */
    private final ServiceTokenClient tokens;

    /** Endpoint and token selectors. */
    private final BackofficeParameterProperties properties;

    /**
     * Creates the authenticated Gateway client.
     * @param gatewayRestClient client pointed exclusively at the platform Gateway
     * @param tokenClient service-token adapter
     * @param parameterProperties endpoint and token selectors
     */
    public BackofficeParameterClient(@Qualifier("gatewayRestClient") RestClient gatewayRestClient,
            ServiceTokenClient tokenClient, BackofficeParameterProperties parameterProperties) {
        this.http = gatewayRestClient;
        this.tokens = tokenClient;
        this.properties = parameterProperties;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getOrganizationInteger(UUID organizationId, String key, int min, int max) {
        requireInputs(organizationId, key);
        try {
            return read(key, min, max, token(organizationId));
        } catch (RestClientResponseException rejected) {
            if (rejected.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw unavailable(rejected);
            }
            return retryAfterRefresh(organizationId, key, min, max);
        } catch (RestClientException | IllegalArgumentException | IllegalStateException
                | ServiceTokenUnavailableException failure) {
            throw unavailable(failure);
        }
    }

    /**
     * Refreshes only the rejected token and retries the idempotent read exactly once.
     * @param organizationId owning organization
     * @param key parameter key
     * @param min smallest accepted value
     * @param max largest accepted value
     * @return the effective value of the organization
     */
    private int retryAfterRefresh(UUID organizationId, String key, int min, int max) {
        try {
            tokens.invalidate(properties.getAudience(), properties.getScope(), organizationId);
            return read(key, min, max, token(organizationId));
        } catch (RestClientException | IllegalArgumentException | IllegalStateException
                | ServiceTokenUnavailableException failure) {
            throw unavailable(failure);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> getOptionalString(UUID organizationId, String key) {
        if (isBlank(key) || isBlank(properties.getPath()) || isBlank(properties.getAudience())
                || isBlank(properties.getScope())) {
            return Optional.empty();
        }
        try {
            return readOptionalString(key, tokenOrOrgless(organizationId));
        } catch (RestClientResponseException rejected) {
            if (rejected.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                return Optional.empty();
            }
            try {
                if (organizationId != null) {
                    tokens.invalidate(properties.getAudience(), properties.getScope(), organizationId);
                } else {
                    tokens.invalidate(properties.getAudience(), properties.getScope(), null, null);
                }
                return readOptionalString(key, tokenOrOrgless(organizationId));
            } catch (RestClientException | IllegalArgumentException | IllegalStateException
                    | ServiceTokenUnavailableException retryFailure) {
                return Optional.empty();
            }
        } catch (RestClientException | IllegalArgumentException | IllegalStateException
                | ServiceTokenUnavailableException failure) {
            return Optional.empty();
        }
    }

    private Optional<String> readOptionalString(String key, String token) {
        ParameterResponse response = http.get()
                .uri(UriComponentsBuilder.fromUriString(properties.getPath()).pathSegment(key).build().toUriString())
                .headers(headers -> headers.setBearerAuth(token))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(ParameterResponse.class);
        if (response == null || !key.equals(response.key())
                || response.value() == null || !response.value().isTextual()) {
            return Optional.empty();
        }
        String text = response.value().asText();
        return isBlank(text) ? Optional.empty() : Optional.of(text);
    }

    private String tokenOrOrgless(UUID organizationId) {
        String token = organizationId != null
                ? tokens.token(properties.getAudience(), properties.getScope(), organizationId)
                : tokens.tokenForServiceOrgless(properties.getAudience(), properties.getScope());
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("The service token is empty");
        }
        return token;
    }

    /**
     * Performs the fresh {@code GET} and validates the exact wire contract.
     * @param key parameter key
     * @param min smallest accepted value
     * @param max largest accepted value
     * @param token bearer token of the persisted organization
     * @return the effective value of the organization
     */
    private int read(String key, int min, int max, String token) {
        ParameterResponse response = http.get()
                .uri(UriComponentsBuilder.fromUriString(properties.getPath()).pathSegment(key).build().toUriString())
                .headers(headers -> headers.setBearerAuth(token))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(ParameterResponse.class);
        if (response == null || !key.equals(response.key())
                || !INTEGER.equalsIgnoreCase(response.valueType())
                || response.version() == null || response.version() < 1) {
            throw unavailable(null);
        }
        JsonNode value = response.value();
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()
                || value.asInt() < min || value.asInt() > max) {
            throw unavailable(null);
        }
        return value.asInt();
    }

    /**
     * Requests the token of the persisted organization, failing closed when it is absent.
     * @param organizationId owning organization
     * @return the bearer token value
     */
    private String token(UUID organizationId) {
        String token = tokens.token(properties.getAudience(), properties.getScope(), organizationId);
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("The service token is empty");
        }
        return token;
    }

    private void requireInputs(UUID organizationId, String key) {
        if (organizationId == null || key == null || key.isBlank()
                || isBlank(properties.getPath()) || isBlank(properties.getAudience())
                || isBlank(properties.getScope())) {
            throw unavailable(null);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseStatusException unavailable(Throwable cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE, cause);
    }

    /**
     * Minimal Backoffice parameter answer; unknown metadata is tolerated.
     * @param key parameter key
     * @param value effective value as JSON
     * @param version version that came with the value, unused for state
     * @param valueType declared value type
     * @param parameterType parameter scope
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ParameterResponse(
            @JsonProperty("key") String key,
            @JsonProperty("value") JsonNode value,
            @JsonProperty("version") Integer version,
            @JsonProperty("value_type") String valueType,
            @JsonProperty("parameter_type") String parameterType) {
    }
}
