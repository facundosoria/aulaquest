package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** In-memory cache of effective COURSE parameters, isolated by organization and key. */
@Component
@SuppressWarnings({"PMD.CommentRequired", "PMD.CommentSize", "PMD.LooseCoupling", "PMD.GodClass",
        "PMD.FieldDeclarationsShouldBeAtStartOfClass", "PMD.AvoidInstantiatingObjectsInLoops"})
public class BackofficeParameterCache {

    private static final Logger LOG = LoggerFactory.getLogger(BackofficeParameterCache.class);
    private static final String COURSE_TYPE = "COURSE";
    private static final String SYSTEM_TYPE = "SYSTEM";
    private static final Duration EFFECTIVE_TTL = Duration.ofMinutes(5);

    private record CacheKey(UUID organizationId, String parameterKey) { }

    private record CachedEffective(BackofficeParameterResponse parameter, Instant expiresAt) { }

    private final BackofficeParameterClient client;
    private final Clock clock;
    private final ConcurrentMap<CacheKey, BackofficeParameterResponse> values = new ConcurrentHashMap<>();
    private final ConcurrentMap<CacheKey, CachedEffective> effectiveValues = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Set<String>> knownKeys = new ConcurrentHashMap<>();
    private final Set<UUID> knownOrganizations = ConcurrentHashMap.newKeySet();
    private final Set<UUID> loadedOrganizations = ConcurrentHashMap.newKeySet();
    private final ConcurrentMap<UUID, Object> organizationLocks = new ConcurrentHashMap<>();
    private final ConcurrentMap<CacheKey, Integer> organizationEventVersions = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Integer> platformEventVersions = new ConcurrentHashMap<>();

    /**
     * Creates the organization-scoped parameter cache.
     *
     * @param backofficeClient client for effective Backoffice values
     */
    @Autowired
    public BackofficeParameterCache(BackofficeParameterClient backofficeClient) {
        this(backofficeClient, Clock.systemUTC());
    }

    /**
     * Creates the organization-scoped parameter cache with an explicit clock for tests.
     *
     * @param backofficeClient client for effective Backoffice values
     * @param timeSource clock used for effective parameter cache expiration
     */
    BackofficeParameterCache(BackofficeParameterClient backofficeClient, Clock timeSource) {
        client = Objects.requireNonNull(backofficeClient, "backofficeClient");
        clock = Objects.requireNonNull(timeSource, "timeSource");
    }

    /**
     * Returns one effective parameter for an organization, loading that organization's defaults on demand.
     *
     * @param organizationId owning organization
     * @param key parameter key
     * @return effective value when Backoffice declares the COURSE parameter
     */
    public Optional<BackofficeParameterResponse> get(UUID organizationId, String key) {
        requireOrganization(organizationId);
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        loadOrganization(organizationId);
        CacheKey cacheKey = new CacheKey(organizationId, key);
        BackofficeParameterResponse cached = values.get(cacheKey);
        if (cached != null) {
            return Optional.of(cached);
        }
        if (!knownKeys.getOrDefault(organizationId, Set.of()).contains(key)) {
            return Optional.empty();
        }
        return fetchOne(cacheKey);
    }

    /**
     * Returns one effective parameter for an organization regardless of COURSE or SYSTEM classification.
     * Non-COURSE effective parameters are cached per organization with a short TTL and never added
     * to the overridable COURSE defaults set.
     *
     * @param organizationId owning organization
     * @param key parameter key
     * @return effective value when Backoffice declares an active parameter with a valid value
     */
    public Optional<BackofficeParameterResponse> getEffective(UUID organizationId, String key) {
        requireOrganization(organizationId);
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        CacheKey cacheKey = new CacheKey(organizationId, key);
        BackofficeParameterResponse courseCached = values.get(cacheKey);
        if (courseCached != null) {
            return Optional.of(courseCached);
        }
        CachedEffective cached = effectiveValues.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
            return Optional.of(cached.parameter());
        }
        return fetchEffectiveOne(cacheKey);
    }

    /**
     * Returns all effective COURSE parameters for one organization.
     *
     * @param organizationId owning organization
     * @return sorted effective values
     */
    public List<BackofficeParameterResponse> getAll(UUID organizationId) {
        requireOrganization(organizationId);
        loadOrganization(organizationId);
        List<String> keys = new ArrayList<>(knownKeys.getOrDefault(organizationId, Set.of()));
        keys.sort(String::compareTo);
        List<BackofficeParameterResponse> result = new ArrayList<>();
        for (String key : keys) {
            get(organizationId, key).ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    /**
     * Returns effective values filtered for a service consumer request.
     *
     * @param organizationId owning organization
     * @param key optional parameter key filter
     * @param consumer optional consumer filter
     * @return matching effective values, sorted by parameter key
     */
    public List<BackofficeParameterResponse> find(UUID organizationId, String key, String consumer) {
        String normalizedKey = normalize(key);
        String normalizedConsumer = normalize(consumer);
        return getAll(organizationId).stream()
                .filter(parameter -> normalizedKey == null
                        || normalizedKey.equals(normalize(parameter.getKey())))
                .filter(parameter -> normalizedConsumer == null || hasConsumer(parameter, normalizedConsumer))
                .sorted(Comparator.comparing(BackofficeParameterResponse::getKey))
                .toList();
    }

    /**
     * Whether this organization has completed its initial Backoffice read.
     *
     * @param organizationId owning organization
     * @return true after a successful read, including an empty result
     */
    public boolean hasValidSnapshot(UUID organizationId) {
        return organizationId != null && loadedOrganizations.contains(organizationId);
    }

    /**
     * Applies a configuration event according to its envelope organization.
     * Organization events update only an existing tuple; platform events evict the key for every organization.
     *
     * @param organizationId event organization, or null for a platform default
     * @param key parameter key
     * @param parameterType parameter classification
     * @param value effective event value
     * @param version monotonic value version
     */
    public void applyGlobalConfigurationChanged(UUID organizationId, String key, String parameterType,
            Object value, Integer version) {
        if (!isCourseParameterEvent(key, parameterType, version)) {
            return;
        }
        if (organizationId == null) {
            applyPlatformChange(key, version);
            return;
        }
        applyOrganizationChange(new CacheKey(organizationId, key), value, version);
    }

    /**
     * Invalidates affected parameter snapshots after a COURSE definition is created.
     *
     * @param organizationId owning organization, or null for a platform definition
     */
    public void invalidateCourseDefaults(UUID organizationId) {
        if (organizationId == null) {
            for (UUID knownOrganization : List.copyOf(knownOrganizations)) {
                invalidateOrganization(knownOrganization);
            }
            return;
        }
        invalidateOrganization(organizationId);
    }

    private void loadOrganization(UUID organizationId) {
        Object lock = organizationLocks.computeIfAbsent(organizationId, ignored -> new Object());
        synchronized (lock) {
            knownOrganizations.add(organizationId);
            if (loadedOrganizations.contains(organizationId)) {
                return;
            }
            List<BackofficeParameterResponse> parameters = client.fetchCourseDefaults(organizationId);
            Set<String> keys = ConcurrentHashMap.newKeySet();
            for (BackofficeParameterResponse parameter : parameters) {
                if (!isUsableCourseParameter(parameter)) {
                    continue;
                }
                keys.add(parameter.getKey());
                values.put(new CacheKey(organizationId, parameter.getKey()), parameter);
            }
            knownKeys.put(organizationId, keys);
            loadedOrganizations.add(organizationId);
        }
    }

    private Optional<BackofficeParameterResponse> fetchOne(CacheKey cacheKey) {
        Object lock = organizationLocks.computeIfAbsent(cacheKey.organizationId(), ignored -> new Object());
        synchronized (lock) {
            BackofficeParameterResponse cached = values.get(cacheKey);
            if (cached != null) {
                return Optional.of(cached);
            }
            try {
                BackofficeParameterResponse fetched = client.fetchCourseDefault(
                        cacheKey.parameterKey(), cacheKey.organizationId());
                if (isUsableCourseParameter(fetched)) {
                    values.put(cacheKey, fetched);
                    return Optional.of(fetched);
                }
            } catch (BackofficeParameterException exception) {
                if (!HttpStatus.NOT_FOUND.equals(exception.getStatus())) {
                    throw exception;
                }
            }
            removeKnownKey(cacheKey);
            return Optional.empty();
        }
    }

    private Optional<BackofficeParameterResponse> fetchEffectiveOne(CacheKey cacheKey) {
        Object lock = organizationLocks.computeIfAbsent(cacheKey.organizationId(), ignored -> new Object());
        synchronized (lock) {
            knownOrganizations.add(cacheKey.organizationId());
            BackofficeParameterResponse courseCached = values.get(cacheKey);
            if (courseCached != null) {
                return Optional.of(courseCached);
            }
            CachedEffective cached = effectiveValues.get(cacheKey);
            Instant now = clock.instant();
            if (cached != null && cached.expiresAt().isAfter(now)) {
                return Optional.of(cached.parameter());
            }
            try {
                BackofficeParameterResponse fetched = client.fetchEffectiveParameter(
                        cacheKey.parameterKey(), cacheKey.organizationId());
                if (isUsableEffectiveParameter(fetched)) {
                    effectiveValues.put(cacheKey, new CachedEffective(fetched, now.plus(EFFECTIVE_TTL)));
                    return Optional.of(fetched);
                }
            } catch (BackofficeParameterException exception) {
                if (!HttpStatus.NOT_FOUND.equals(exception.getStatus())) {
                    throw exception;
                }
            }
            effectiveValues.remove(cacheKey);
            return Optional.empty();
        }
    }

    private void applyPlatformChange(String key, Integer version) {
        AtomicBoolean changed = new AtomicBoolean();
        platformEventVersions.compute(key, (ignored, previous) -> {
            if (previous == null || version > previous) {
                changed.set(true);
                return version;
            }
            return previous;
        });
        if (!changed.get()) {
            return;
        }
        for (UUID organizationId : List.copyOf(knownOrganizations)) {
            Object lock = organizationLocks.computeIfAbsent(organizationId, ignored -> new Object());
            synchronized (lock) {
                CacheKey cacheKey = new CacheKey(organizationId, key);
                values.remove(cacheKey);
                effectiveValues.remove(cacheKey);
            }
        }
    }

    private void applyOrganizationChange(CacheKey cacheKey, Object value, Integer version) {
        Object lock = organizationLocks.computeIfAbsent(cacheKey.organizationId(), ignored -> new Object());
        synchronized (lock) {
            AtomicBoolean changed = new AtomicBoolean();
            organizationEventVersions.compute(cacheKey, (ignored, previous) -> {
                if (previous == null || version > previous) {
                    changed.set(true);
                    return version;
                }
                return previous;
            });
            if (!changed.get()) {
                return;
            }
            effectiveValues.remove(cacheKey);
            BackofficeParameterResponse current = values.get(cacheKey);
            if (current == null) {
                return;
            }
            if (!hasExpectedValueType(current.getValueType(), value)) {
                LOG.warn("Ignoring invalid organization value for course parameter {}: expected {} value",
                        cacheKey.parameterKey(), current.getValueType());
                return;
            }
            BackofficeParameterResponse updated = copy(current);
            updated.setValue(value);
            updated.setVersion(version);
            values.put(cacheKey, updated);
        }
    }

    private void invalidateOrganization(UUID organizationId) {
        Object lock = organizationLocks.computeIfAbsent(organizationId, ignored -> new Object());
        synchronized (lock) {
            values.keySet().removeIf(key -> organizationId.equals(key.organizationId()));
            effectiveValues.keySet().removeIf(key -> organizationId.equals(key.organizationId()));
            knownKeys.remove(organizationId);
            loadedOrganizations.remove(organizationId);
            organizationEventVersions.keySet().removeIf(key -> organizationId.equals(key.organizationId()));
        }
    }

    private void removeKnownKey(CacheKey cacheKey) {
        values.remove(cacheKey);
        Set<String> keys = knownKeys.get(cacheKey.organizationId());
        if (keys != null) {
            keys.remove(cacheKey.parameterKey());
        }
    }

    private boolean isCourseParameterEvent(String key, String parameterType, Integer version) {
        return key != null && !key.isBlank()
                && (parameterType == null || COURSE_TYPE.equalsIgnoreCase(parameterType))
                && version != null;
    }

    private boolean isUsableCourseParameter(BackofficeParameterResponse parameter) {
        return isUsableParameter(parameter, COURSE_TYPE::equalsIgnoreCase);
    }

    private boolean isUsableEffectiveParameter(BackofficeParameterResponse parameter) {
        return isUsableParameter(parameter,
                type -> COURSE_TYPE.equalsIgnoreCase(type) || SYSTEM_TYPE.equalsIgnoreCase(type));
    }

    private boolean isUsableParameter(BackofficeParameterResponse parameter, Predicate<String> allowedType) {
        if (parameter == null || parameter.getKey() == null || parameter.getKey().isBlank()
                || parameter.getVersion() == null || parameter.getParameterType() == null
                || !allowedType.test(parameter.getParameterType())) {
            return false;
        }
        boolean valid = hasExpectedValueType(parameter.getValueType(), parameter.getValue());
        if (!valid) {
            LOG.warn("Ignoring invalid cached value for course parameter {}: expected {} value",
                    parameter.getKey(), parameter.getValueType());
        }
        return valid;
    }

    private boolean hasExpectedValueType(String valueType, Object value) {
        if (valueType == null || valueType.isBlank() || value == null) {
            return true;
        }
        return switch (valueType.trim().toUpperCase(Locale.ROOT)) {
            case "INTEGER" -> value instanceof Byte || value instanceof Short
                    || value instanceof Integer || value instanceof Long || value instanceof java.math.BigInteger;
            case "NUMBER", "DECIMAL" -> value instanceof Number;
            case "BOOLEAN" -> value instanceof Boolean;
            case "STRING" -> value instanceof String;
            case "OBJECT" -> value instanceof Map;
            case "ARRAY", "LIST" -> value instanceof java.util.Collection || value.getClass().isArray();
            default -> true;
        };
    }

    private BackofficeParameterResponse copy(BackofficeParameterResponse source) {
        BackofficeParameterResponse target = new BackofficeParameterResponse();
        target.setKey(source.getKey());
        target.setName(source.getName());
        target.setDescription(source.getDescription());
        target.setValue(source.getValue());
        target.setVersion(source.getVersion());
        target.setStatus(source.getStatus());
        target.setValueType(source.getValueType());
        target.setConsumers(source.getConsumers());
        target.setConstraints(source.getConstraints());
        target.setParameterType(source.getParameterType());
        target.setUpdatedAt(source.getUpdatedAt());
        return target;
    }

    private boolean hasConsumer(BackofficeParameterResponse parameter, String consumer) {
        return parameter.getConsumers() != null && parameter.getConsumers().stream()
                .map(this::normalize)
                .anyMatch(consumer::equals);
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private void requireOrganization(UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId is required to read course parameters");
    }
}
