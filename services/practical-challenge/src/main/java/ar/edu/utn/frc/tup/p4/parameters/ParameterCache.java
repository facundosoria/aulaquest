package ar.edu.utn.frc.tup.p4.parameters;

import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory copy of values the Backoffice published for the {@code t05.*} keys. Organization values and platform
 * values occupy separate keys; an organization read never falls back to the platform or a local default.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class ParameterCache {

    /** Last value and version received for each organization and key. */
    private final Map<CacheKey, CachedParameter> values = new ConcurrentHashMap<>();

    /**
     * Stores a tenant or platform value using an independent version sequence.
     * @param organizationId tenant owner
     * @param key the parameter key
     * @param value the value received
     * @param version the version that came with it
     * @return whether the cache changed
     */
    @SuppressWarnings("PMD.CompareObjectsWithEquals") // Identity on purpose: was the freshly built entry kept?
    public boolean update(UUID organizationId, String key, JsonNode value, int version) {
        Objects.requireNonNull(organizationId, "organizationId");
        return merge(new CacheKey(organizationId, key), value, version);
    }

    /** Stores a platform value using its independent version sequence.
     * @param key parameter key
     * @param value the value received
     * @param version the version that came with it
     * @return whether the cache changed
     */
    @SuppressWarnings("PMD.CompareObjectsWithEquals") // Identity on purpose: was the freshly built entry kept?
    public boolean updatePlatformDefault(String key, JsonNode value, int version) {
        return merge(new CacheKey(null, key), value, version);
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // Identity on purpose: was the freshly built entry kept?
    private boolean merge(CacheKey key, JsonNode value, int version) {
        CachedParameter incoming = new CachedParameter(value, version);
        return values.merge(key, incoming,
                (current, candidate) -> candidate.version() > current.version() ? candidate : current) == incoming;
    }

    /** Invalidates the platform default so all organizations use their factory default until refreshed.
     * @param key parameter key
     */
    public void invalidatePlatformDefault(String key) {
        values.remove(new CacheKey(null, key));
    }

    /**
     * Reads only the value owned by the requested organization.
     * @param organizationId tenant owner, or {@code null} for the platform default
     * @param key the parameter key
     * @param min smallest accepted value
     * @param max largest accepted value
     * @return the organization value
     * @throws ResponseStatusException when the tenant or its usable value is absent
     */
    public int getOrganizationInteger(UUID organizationId, String key, int min, int max) {
        if (organizationId == null) {
            throw unavailable();
        }
        return integerValue(values.get(new CacheKey(organizationId, key)), key, min, max);
    }

    /** Reads only a platform value; this method is never a fallback for organization reads.
     * @param key parameter key
     * @param min smallest accepted value
     * @param max largest accepted value
     * @return the platform value
     * @throws ResponseStatusException when the value is absent or unusable
     */
    public int getPlatformInteger(String key, int min, int max) {
        return integerValue(values.get(new CacheKey(null, key)), key, min, max);
    }

    private static int integerValue(CachedParameter cached, String key, int min, int max) {
        JsonNode value = cached == null ? null : cached.value();
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()
                || value.asInt() < min || value.asInt() > max) {
            log.warn("Parameter {} has no usable value in the requested scope", key);
            throw unavailable();
        }
        return value.asInt();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "The organization parameter is not available");
    }

    /**
     * Value and version of one cached key.
     * @param value the value received
     * @param version the version that came with it
     */
    private record CachedParameter(JsonNode value, int version) {
    }

    /** Organization-scoped parameter version key.
     * @param organizationId owning organization, or {@code null} for the platform default
     * @param key parameter key
     */
    private record CacheKey(UUID organizationId, String key) {
    }
}
