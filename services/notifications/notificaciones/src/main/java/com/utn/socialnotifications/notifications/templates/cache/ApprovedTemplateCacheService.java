package com.utn.socialnotifications.notifications.templates.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Fail-open cache of approved notification templates keyed by event type (G02-T10).
 *
 * <p>Backs the {@code notifications:templates:approved:{eventType}} Redis key with a cache-aside
 * strategy. A real miss, an unavailable Redis and a corrupt entry are all treated as "not cached"
 * so callers fall back to the database instead of failing. Redis access failures are caught as
 * {@link DataAccessException}, logged as warnings and not propagated.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ApprovedTemplateCacheService {

    /** Logger for cache failures, kept at WARN so a down Redis does not spam ERROR-level alerts. */
    private static final Logger LOG = LoggerFactory.getLogger(ApprovedTemplateCacheService.class);

    /** Key prefix shared by every cached approved template. */
    private static final String KEY_PREFIX = "notifications:templates:approved:";

    /** String-based Redis client. */
    private final StringRedisTemplate redisTemplate;

    /** JSON codec used for the cache value. */
    private final ObjectMapper objectMapper;

    /** Time-to-live applied to every cache write. */
    private final Duration ttl;

    /**
     * Creates the cache service.
     *
     * @param stringRedisTemplate string-based Redis client.
     * @param mapper JSON codec.
     * @param properties configurable TTL for cached templates.
     */
    public ApprovedTemplateCacheService(final StringRedisTemplate stringRedisTemplate,
                                        final ObjectMapper mapper,
                                        final ApprovedTemplateCacheProperties properties) {
        this.redisTemplate = stringRedisTemplate;
        this.objectMapper = mapper;
        this.ttl = properties.ttl();
    }

    /**
     * Reads the cached approved template for an event type.
     *
     * @param eventType event type identifier.
     * @return the cached template, or empty on a miss, a Redis failure or a corrupt entry.
     */
    public Optional<NotificationTemplate> get(final String eventType) {
        try {
            String raw = redisTemplate.opsForValue().get(keyFor(eventType));
            return raw == null ? Optional.empty() : Optional.of(deserialize(raw));
        } catch (DataAccessException ex) {
            logFailure("get", eventType, ex);
            return Optional.empty();
        } catch (JsonProcessingException ex) {
            logCorrupt(eventType, ex);
            return Optional.empty();
        }
    }

    /**
     * Caches an approved template, overwriting any previous value for the event type.
     *
     * @param eventType event type identifier.
     * @param template template to cache.
     */
    public void put(final String eventType, final NotificationTemplate template) {
        try {
            redisTemplate.opsForValue().set(keyFor(eventType), serialize(template), ttl);
        } catch (DataAccessException ex) {
            logFailure("put", eventType, ex);
        } catch (JsonProcessingException ex) {
            logCorrupt(eventType, ex);
        }
    }

    /**
     * Removes the cached template for an event type, used after an approval or deprecation.
     *
     * @param eventType event type identifier.
     */
    public void evict(final String eventType) {
        try {
            redisTemplate.delete(keyFor(eventType));
        } catch (DataAccessException ex) {
            logFailure("evict", eventType, ex);
        }
    }

    /**
     * Serializes a domain template to its cache representation.
     *
     * @param template template to serialize.
     * @return JSON text.
     * @throws JsonProcessingException when the snapshot cannot be serialized.
     */
    private String serialize(final NotificationTemplate template) throws JsonProcessingException {
        return objectMapper.writeValueAsString(CachedNotificationTemplate.from(template));
    }

    /**
     * Deserializes a cache value back into the domain model.
     *
     * @param raw JSON text.
     * @return the domain template.
     * @throws JsonProcessingException when the text is not a valid snapshot.
     */
    private NotificationTemplate deserialize(final String raw) throws JsonProcessingException {
        return objectMapper.readValue(raw, CachedNotificationTemplate.class).toDomain();
    }

    /**
     * Builds the cache key for an event type.
     *
     * @param eventType event type identifier.
     * @return cache key.
     */
    private static String keyFor(final String eventType) {
        return KEY_PREFIX + eventType;
    }

    /**
     * Logs a cache failure at WARN without propagating it; this is the core of the fail-open contract.
     *
     * @param operation name of the failed operation, for diagnostics.
     * @param eventType event type affected by the failure.
     * @param ex the Redis failure that was swallowed.
     */
    private static void logFailure(final String operation, final String eventType, final Exception ex) {
        LOG.warn("Redis unavailable during approved-template cache '{}' for event type {}; falling back to the database.",
                operation, eventType, ex);
    }

    /**
     * Logs and discards a corrupt cache entry, treating it as a miss.
     *
     * @param eventType event type affected by the corrupt entry.
     * @param ex the deserialization failure.
     */
    private static void logCorrupt(final String eventType, final Exception ex) {
        LOG.warn("Discarding corrupt cached approved template for event type {}.", eventType, ex);
    }
}
