package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Shared durable store of versioned dynamic parameters announced by Backoffice
 * on {@code administration.events} (issue #360).
 *
 * <p>Applies monotonic version checks per {@code param_key} and falls back to the
 * caller's factory default when a key is absent or its value is outside the expected bounds.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class ParameterCache {

    /** Diagnostic logger for type or range mismatches on cached values. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ParameterCache.class);

    /** Shared persistence makes updates visible to all replicas and restarts. */
    private final JdbcTemplate jdbc;
    /** Parameter JSON codec. */
    private final ObjectMapper mapper;

    /** Platform defaults keyed by {@code param_key}. */
    private final Map<String, CachedParameter> platformValues = new ConcurrentHashMap<>();
    /** Organization overrides keyed first by organization, then by {@code param_key}. */
    private final Map<UUID, Map<String, CachedParameter>> organizationValues = new ConcurrentHashMap<>();

    /** Creates an isolated in-memory cache for non-runtime fixtures. */
    public ParameterCache() {
        jdbc = null;
        mapper = null;
    }

    /** Creates the runtime shared store.
     * @param database shared application database
     * @param json parameter JSON codec
     */
    @Autowired
    public ParameterCache(JdbcTemplate database, ObjectMapper json) {
        jdbc = database;
        mapper = json;
    }

    /**
     * Stores or updates a parameter value when the incoming version is strictly newer
     * than the currently cached version for that key.
     *
     * @param key parameter identifier ({@code param_key})
     * @param value JSON value node
     * @param version parameter revision number (must be positive)
     */
    public void update(String key, JsonNode value, int version) {
        update(null, key, value, version);
    }

    /**
     * Stores a platform default or an organization-specific override.
     *
     * @param organizationId organization scope, or {@code null} for the platform default
     * @param key parameter identifier ({@code param_key})
     * @param value JSON value node
     * @param version parameter revision number (must be positive)
     */
    public void update(UUID organizationId, String key, JsonNode value, int version) {
        if (key == null || key.isBlank() || value == null || value.isMissingNode() || value.isNull() || version < 1) {
            return;
        }
        if (jdbc != null) {
            jdbc.update("INSERT INTO dynamic_parameter (scope, param_key, value_json, revision) VALUES (?, ?, ?, ?) "
                    + "ON CONFLICT (scope, param_key) DO UPDATE SET value_json = EXCLUDED.value_json, "
                    + "revision = EXCLUDED.revision WHERE dynamic_parameter.revision < EXCLUDED.revision",
                    scope(organizationId), key, value.toString(), version);
            return;
        }
        Map<String, CachedParameter> values = organizationId == null
                ? platformValues
                : organizationValues.computeIfAbsent(organizationId, ignored -> new ConcurrentHashMap<>());
        values.merge(key, new CachedParameter(value, version),
                (current, incoming) -> incoming.version() > current.version() ? incoming : current);
    }

    /**
     * Resolves an integer parameter from the cache, falling back to {@code factoryDefault}
     * if absent or not an integral number.
     *
     * @param key parameter identifier
     * @param factoryDefault fallback value from {@link ParameterCatalog}
     * @return cached integer or factory default
     */
    public int getInteger(String key, int factoryDefault) {
        return getInteger(null, key, factoryDefault);
    }

    /** Resolves an integer for one organization, falling back to the platform value and then the catalog.
     * @param organizationId organization whose override is requested, or {@code null} for platform scope
     * @param key parameter identifier
     * @param factoryDefault catalog fallback
     * @return cached integer or fallback
     */
    public int getInteger(UUID organizationId, String key, int factoryDefault) {
        int fallback = organizationId == null ? factoryDefault : getInteger(null, key, factoryDefault);
        CachedParameter cached = cachedValue(organizationId, key);
        if (cached == null) {
            return fallback;
        }
        JsonNode node = cached.value();
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            LOGGER.warn("DYNAMIC_PARAMETER_TYPE_MISMATCH key={} expected=INTEGER fallback={}", key, fallback);
            return fallback;
        }
        return node.intValue();
    }

    /**
     * Resolves an integer parameter bounded by {@code [min, max]}, falling back to
     * {@code factoryDefault} when absent, non-integral, or out of range.
     *
     * @param key parameter identifier
     * @param factoryDefault fallback value from {@link ParameterCatalog}
     * @param min minimum allowed value (inclusive)
     * @param max maximum allowed value (inclusive)
     * @return valid cached integer or factory default
     */
    public int getBoundedInteger(String key, int factoryDefault, int min, int max) {
        return getBoundedInteger(null, key, factoryDefault, min, max);
    }

    /** Resolves a bounded integer with organization and platform fallbacks.
     * @param organizationId organization whose override is requested, or {@code null} for platform scope
     * @param key parameter identifier
     * @param factoryDefault catalog fallback
     * @param min minimum allowed value (inclusive)
     * @param max maximum allowed value (inclusive)
     * @return cached integer or fallback
     */
    public int getBoundedInteger(UUID organizationId, String key, int factoryDefault, int min, int max) {
        int fallback = organizationId == null ? factoryDefault : getBoundedInteger(null, key, factoryDefault, min, max);
        int candidate = getInteger(organizationId, key, fallback);
        if (candidate < min || candidate > max) {
            LOGGER.warn("DYNAMIC_PARAMETER_OUT_OF_RANGE key={} value={} min={} max={} fallback={}",
                    key, candidate, min, max, fallback);
            return fallback;
        }
        return candidate;
    }

    /**
     * Returns the cached version for a key, or {@code 0} when not present.
     *
     * @param key parameter identifier
     * @return cached version or zero
     */
    public int versionOf(String key) {
        return versionOf(null, key);
    }

    /** Returns the effective cached revision for one organization.
     * @param organizationId organization whose override is requested, or {@code null} for platform scope
     * @param key parameter identifier
     * @return organization revision, platform revision, or zero
     */
    public int versionOf(UUID organizationId, String key) {
        CachedParameter cached = cachedValue(organizationId, key);
        return cached == null ? 0 : cached.version();
    }

    private CachedParameter cachedValue(UUID organizationId, String key) {
        if (jdbc != null) {
            CachedParameter found = jdbc.query("SELECT value_json, revision FROM dynamic_parameter "
                    + "WHERE scope = ? AND param_key = ?", (row, index) -> {
                        try {
                            return new CachedParameter(mapper.readTree(row.getString(1)), row.getInt(2));
                        } catch (JsonProcessingException invalid) {
                            throw new IllegalStateException("Invalid persisted dynamic parameter", invalid);
                        }
                    }, scope(organizationId), key).stream().findFirst().orElse(null);
            return found == null && organizationId != null ? cachedValue(null, key) : found;
        }
        if (organizationId != null) {
            Map<String, CachedParameter> overrides = organizationValues.get(organizationId);
            CachedParameter override = overrides == null ? null : overrides.get(key);
            if (override != null) {
                return override;
            }
        }
        return platformValues.get(key);
    }

    private String scope(UUID organizationId) {
        return organizationId == null ? "platform" : organizationId.toString();
    }

    /**
     * Cached parameter value and its version.
     *
     * @param value JSON value node
     * @param version positive revision number
     */
    public record CachedParameter(JsonNode value, int version) {
    }
}
