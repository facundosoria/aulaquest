package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Host-owned, evictable service-token provider with a bounded single-flight cache.
 * It owns the client-credentials exchange, so one exact identity can be evicted.
 */
@SuppressWarnings("PMD.GodClass") // cache, eviction and metrics share one authoritative token owner
public class RefreshingServiceTokenProvider implements ServiceTokenProvider, ServiceTokenInvalidator {

    /** Seconds before the token expiry from which the token is no longer reused. */
    private static final long REFRESH_MARGIN_SECONDS = 30;

    /** Initial capacity of the bounded token cache. */
    private static final int CACHE_INITIAL_CAPACITY = 16;

    /** Load factor of the bounded token cache. */
    private static final float CACHE_LOAD_FACTOR = 0.75f;

    /** Number of dot-separated parts of a JWT. */
    private static final int JWT_PARTS = 3;

    /** Top-level {@code exp} member of the JWT payload. */
    private static final Pattern EXPIRATION_PATTERN = Pattern.compile("\"exp\"\\s*:\\s*(\\d+)");

    /** Instrumented client pointed at the Gateway. */
    private final RestClient client;

    /** Service-token endpoint and client credentials. */
    private final AuthzProperties.ServiceToken properties;

    /** Time source of the cache and of the token expiry. */
    private final Clock clock;

    /** Bounded least-recently-used token cache. */
    private final Map<Key, CachedToken> cache;

    /** One in-flight exchange per key. */
    private final Map<Key, Flight> inFlight = new HashMap<>();

    /** Cache hit counter. */
    private final Counter cacheHits;

    /** Cache miss counter. */
    private final Counter cacheMisses;

    /** Single-flight waiter counter. */
    private final Counter singleFlightWaits;

    /** Successful issuance counter. */
    private final Counter requests;

    /** Failed issuance counter. */
    private final Counter failures;

    /**
     * Creates the provider.
     * @param gatewayClient instrumented client pointed at the Gateway
     * @param tokenProperties service-token endpoint and credentials
     * @param timeSource time source of the cache and of the token expiry
     * @param meters meter registry, or {@code null} when metrics are not configured
     */
    public RefreshingServiceTokenProvider(RestClient gatewayClient, AuthzProperties.ServiceToken tokenProperties,
            Clock timeSource, MeterRegistry meters) {
        this.client = gatewayClient;
        this.properties = tokenProperties;
        this.clock = timeSource;
        this.cache = new LinkedHashMap<>(CACHE_INITIAL_CAPACITY, CACHE_LOAD_FACTOR, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, CachedToken> eldest) {
                return size() > properties.getCacheMaxEntries();
            }
        };
        this.cacheHits = counter(meters, "cache_hit");
        this.cacheMisses = counter(meters, "cache_miss");
        this.singleFlightWaits = counter(meters, "single_flight_wait");
        this.requests = valueCounter(meters, "authz.service.token.issuance");
        this.failures = valueCounter(meters, "authz.service.token.failures");
        if (meters != null) {
            Gauge.builder("authz.service.token.cache.size", this, RefreshingServiceTokenProvider::cacheSize)
                    .register(meters);
        }
    }

    /** {@inheritDoc} */
    @Override
    public String token(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId) {
        Key key = key(audience, scopes, onBehalfOf, organizationId);
        Flight flight;
        boolean owner;
        synchronized (cache) {
            CachedToken cached = cache.get(key);
            if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
                increment(cacheHits);
                return cached.value();
            }
            cache.remove(key);
            increment(cacheMisses);
            flight = inFlight.get(key);
            owner = flight == null;
            if (owner) {
                if (inFlight.size() >= properties.getCacheMaxEntries()) {
                    increment(failures);
                    throw new ServiceTokenUnavailableException();
                }
                flight = new Flight();
                inFlight.put(key, flight);
            } else {
                increment(singleFlightWaits);
            }
        }
        if (!owner) {
            return await(flight.future).value();
        }
        return issue(key, flight);
    }

    /** {@inheritDoc} */
    @Override
    public void invalidate(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId) {
        Key key = key(audience, scopes, onBehalfOf, organizationId);
        synchronized (cache) {
            cache.remove(key);
            Flight flight = inFlight.remove(key);
            if (flight != null) {
                flight.invalidated = true;
            }
        }
    }

    /**
     * Size of the token cache, for the bounded-cache metric and tests.
     * @return cached token count
     */
    public int cacheSize() {
        synchronized (cache) {
            return cache.size();
        }
    }

    private String issue(Key key, Flight flight) {
        CachedToken fresh;
        try {
            fresh = requestToken(key);
        } catch (RuntimeException failure) {
            synchronized (cache) {
                inFlight.remove(key, flight);
            }
            increment(failures);
            flight.future.completeExceptionally(failure);
            throw unavailable(failure);
        }
        synchronized (cache) {
            inFlight.remove(key, flight);
            if (!flight.invalidated) {
                cache.put(key, fresh);
            }
        }
        flight.future.complete(fresh);
        return fresh.value();
    }

    private CachedToken requestToken(Key key) {
        requireCredentials();
        Map<String, String> body = new LinkedHashMap<>();
        body.put("client_id", properties.getClientId());
        body.put("client_secret", properties.getClientSecret());
        body.put("grant_type", "client_credentials");
        body.put("scope", String.join(" ", key.scopes()));
        body.put("audience", key.audience());
        if (key.onBehalfOf() != null) {
            body.put("on_behalf_of", key.onBehalfOf().toString());
        }
        if (key.organizationId() != null) {
            body.put("organization_id", key.organizationId().toString());
        }
        Map<String, Object> answer;
        try {
            answer = client.post()
                    .uri(properties.getUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() { });
        } catch (RestClientException failure) {
            throw unavailable(failure);
        }
        Object value = answer == null ? null : answer.get("access_token");
        if (!(value instanceof String token) || token.isBlank()) {
            throw new ServiceTokenUnavailableException();
        }
        Instant expiresAt = expiration(token).minusSeconds(REFRESH_MARGIN_SECONDS);
        if (!expiresAt.isAfter(clock.instant())) {
            throw new ServiceTokenUnavailableException();
        }
        increment(requests);
        return new CachedToken(token, expiresAt);
    }

    private void requireCredentials() {
        if (blank(properties.getUrl()) || blank(properties.getClientId())
                || blank(properties.getClientSecret())) {
            throw new ServiceTokenUnavailableException();
        }
    }

    private static Instant expiration(String token) {
        String[] parts = token.split("\\.", -1);
        if (parts.length != JWT_PARTS) {
            throw new ServiceTokenUnavailableException();
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            Matcher expiration = EXPIRATION_PATTERN.matcher(payload);
            if (!expiration.find()) {
                throw new ServiceTokenUnavailableException();
            }
            return Instant.ofEpochSecond(Long.parseLong(expiration.group(1)));
        } catch (RuntimeException invalidToken) {
            throw unavailable(invalidToken);
        }
    }

    private static Key key(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId) {
        if (audience == null || audience.isBlank() || !audience.equals(audience.trim())) {
            throw new IllegalArgumentException("Audience and at least one scope are required");
        }
        if (scopes == null || scopes.isEmpty()) {
            throw new IllegalArgumentException("Audience and at least one scope are required");
        }
        Set<String> normalized = new TreeSet<>();
        for (String scope : scopes) {
            if (scope == null || scope.isBlank()) {
                throw new IllegalArgumentException("Scopes must not be blank");
            }
            normalized.add(scope.trim());
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("At least one scope is required");
        }
        return new Key(audience, List.copyOf(normalized), onBehalfOf, organizationId);
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // rethrows the stored cause, keeping its trace
    private static CachedToken await(CompletableFuture<CachedToken> future) {
        try {
            return future.join();
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw failure;
        }
    }

    private static ServiceTokenUnavailableException unavailable(Throwable cause) {
        ServiceTokenUnavailableException unavailable = new ServiceTokenUnavailableException();
        unavailable.initCause(cause);
        return unavailable;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static Counter counter(MeterRegistry meters, String result) {
        return meters == null ? null
                : Counter.builder("authz.service.token.cache.requests").tag("result", result).register(meters);
    }

    private static Counter valueCounter(MeterRegistry meters, String name) {
        return meters == null ? null : Counter.builder(name).register(meters);
    }

    private static void increment(Counter counter) {
        if (counter != null) {
            counter.increment();
        }
    }

    /** Normalized cache key: audience, sorted scopes, actor and organization.
     * @param audience destination service identifier
     * @param scopes normalized destination scopes
     * @param onBehalfOf delegated person, or {@code null}
     * @param organizationId owner, or {@code null} only for an explicit orgless call
     */
    private record Key(String audience, List<String> scopes, UUID onBehalfOf, UUID organizationId) {
    }

    /** One issued token and its reuse deadline.
     * @param value bearer token value
     * @param expiresAt instant from which the token is no longer reused
     */
    private record CachedToken(String value, Instant expiresAt) {
    }

    /** One in-flight exchange; invalidation during it blocks re-caching. */
    private static final class Flight {

        /** Waiters share the result of the single exchange. */
        private final CompletableFuture<CachedToken> future = new CompletableFuture<>();

        /** Set when the exact key is invalidated while the exchange is in flight. */
        private boolean invalidated;
    }
}
