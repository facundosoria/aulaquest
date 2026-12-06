package ar.edu.utn.frc.tup.p4.common.integration;

import ar.edu.utn.frc.tup.p4.configs.ServiceClientProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Requests client_credentials tokens to the Gateway and caches each one per
 * audience and scope until shortly before it expires (Skill Hub
 * micro-to-micro-calls-with-a-service-token). Never logs tokens or secrets.
 */
@Slf4j
@RequiredArgsConstructor
public class ClientCredentialsTokenProvider implements ServiceTokenProvider {

    /** Grant type sent to the token endpoint. */
    static final String GRANT_TYPE = "client_credentials";

    /** Lifetime assumed when the token endpoint omits the expiry. */
    static final Duration DEFAULT_TTL = Duration.ofSeconds(60);

    /** Separator of audience and scope in the cache key. */
    private static final String KEY_SEPARATOR = "|";

    /** Client pointed at the Gateway, which exposes the token endpoint. */
    private final RestClient gatewayRestClient;

    /** Client id, secret and token endpoint of the Backoffice. */
    private final ServiceClientProperties properties;

    /** Mapper of the token request and response bodies. */
    private final ObjectMapper objectMapper;

    /** Clock that decides when a cached token must be renewed. */
    private final Clock clock;

    /** Cached tokens by audience and scope. */
    private final Map<String, CachedToken> cache = new ConcurrentHashMap<>();

    /**
     * {@inheritDoc}
     */
    @Override
    public String tokenFor(String audience, String scope) {
        return tokenFor(audience, scope, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String tokenFor(String audience, String scope, String onBehalfOf) {
        return obtain(audience, scope, onBehalfOf, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String tokenForOrganization(String audience, String scope, UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return obtain(audience, scope, null, organizationId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void invalidateForOrganization(String audience, String scope, UUID organizationId) {
        cache.remove(cacheKey(audience, scope, null, organizationId));
    }

    // The cached token of the audience, scope, actor and organization, or a
    // new one when it is missing or about to expire.
    private String obtain(String audience, String scope, String onBehalfOf, UUID organizationId) {
        String key = cacheKey(audience, scope, onBehalfOf, organizationId);
        Instant now = clock.instant();
        CachedToken cached = cache.get(key);
        if (cached != null && now.isBefore(cached.renewAt())) {
            return cached.value();
        }
        CachedToken fresh = requestToken(audience, scope, onBehalfOf, organizationId, now);
        cache.put(key, fresh);
        return fresh.value();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void invalidate(String audience, String scope) {
        invalidate(audience, scope, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void invalidate(String audience, String scope, String onBehalfOf) {
        cache.remove(cacheKey(audience, scope, onBehalfOf, null));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isProvisioned() {
        return properties.isProvisioned();
    }

    // Asks the identity service for a new token of the audience and scope,
    // with the signed actor and the organization it asserts, if any.
    private CachedToken requestToken(String audience, String scope, String onBehalfOf,
            UUID organizationId, Instant now) {
        if (!isProvisioned()) {
            throw new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The Backoffice service client is not provisioned; no token for " + audience, null);
        }
        String response;
        try {
            response = gatewayRestClient.post()
                    .uri(properties.getTokenPath())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(tokenRequest(audience, scope, onBehalfOf, organizationId))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException rejected) {
            log.warn("Token endpoint refused audience={} scope={} with status {}",
                    audience, scope, rejected.getStatusCode().value());
            throw new ServiceTokenException(HttpStatus.BAD_GATEWAY,
                    "The identity service did not issue a service token for " + audience, rejected);
        } catch (ResourceAccessException unreachable) {
            throw new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The identity service is unreachable; no service token for " + audience, unreachable);
        }
        return readToken(response, audience, now);
    }

    /** Serializes a client_credentials request in the users-service wire format.
     * @param audience peer service
     * @param scope operation the token allows
     * @param onBehalfOf optional signed actor id
     * @param organizationId optional organization the token asserts
     * @return the JSON body
     */
    private String tokenRequest(String audience, String scope, String onBehalfOf, UUID organizationId) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("client_id", properties.getClientId());
        body.put("client_secret", properties.getClientSecret());
        body.put("grant_type", GRANT_TYPE);
        body.put("scope", scope);
        body.put("audience", audience);
        if (onBehalfOf != null && !onBehalfOf.isBlank()) {
            body.put("on_behalf_of", onBehalfOf);
        }
        if (organizationId != null) {
            body.put("organization_id", organizationId.toString());
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize the token request", e);
        }
    }

    private static String cacheKey(String audience, String scope, String onBehalfOf, UUID organizationId) {
        String key = audience + KEY_SEPARATOR + scope + KEY_SEPARATOR + (onBehalfOf == null ? "" : onBehalfOf);
        return organizationId == null ? key : key + KEY_SEPARATOR + organizationId;
    }

    /**
     * Reads the token and its lifetime, in snake_case or camelCase.
     *
     * @param response body returned by the token endpoint
     * @param audience service the token is issued for, for the message
     * @param now instant of the request
     * @return the token and the instant to renew it
     */
    private CachedToken readToken(String response, String audience, Instant now) {
        JsonNode json = parse(response);
        String token = firstText(json, "access_token", "accessToken");
        if (token == null) {
            throw new ServiceTokenException(HttpStatus.BAD_GATEWAY,
                    "The identity service answered without a service token for " + audience, null);
        }
        Duration ttl = DEFAULT_TTL;
        JsonNode expiresIn = json.has("expires_in") ? json.get("expires_in") : json.path("expiresIn");
        if (expiresIn.canConvertToLong() && expiresIn.asLong() > 0) {
            ttl = Duration.ofSeconds(expiresIn.asLong());
        }
        Instant renewAt = now.plus(ttl).minusSeconds(properties.getExpirySkewSeconds());
        return new CachedToken(token, renewAt.isAfter(now) ? renewAt : now.plus(ttl));
    }

    /**
     * Parses the token response, empty when it is not valid JSON.
     *
     * @param response the raw body
     * @return the JSON tree, never null
     */
    private JsonNode parse(String response) {
        if (response == null) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(response);
        } catch (JsonProcessingException e) {
            return objectMapper.createObjectNode();
        }
    }

    /**
     * Text of the first non-blank field among the given names.
     *
     * @param json the JSON object
     * @param fields candidate names, in order
     * @return the text, or null when none is present
     */
    private static String firstText(JsonNode json, String... fields) {
        for (String field : fields) {
            JsonNode value = json.get(field);
            if (value != null && value.isTextual() && !value.asText().isBlank()) {
                return value.asText();
            }
        }
        return null;
    }

    /**
     * Token kept in memory until the instant it must be renewed.
     *
     * @param value the raw access token
     * @param renewAt instant from which a new token is requested
     */
    private record CachedToken(String value, Instant renewAt) {
    }
}
