package com.utn.socialnotifications.notifications.cache;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * Fail-open cache for the per-user unread notification counter.
 *
 * <p>Backs the {@code notifications:unread_count:{userId}} Redis key with a cache-aside strategy:
 * callers treat a real cache miss and any Redis failure identically, falling back to the database
 * in both cases. Every method here swallows {@link DataAccessException} (connection loss, timeouts
 * and {@code RedisSystemException} alike) and {@code get} also swallows a non-numeric cached value,
 * logging a warning instead of propagating them, so a broken Redis never surfaces as an HTTP error.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class UnreadCountCacheService {

    /** Logger for cache failures, kept at WARN so a down Redis does not spam ERROR-level alerts. */
    private static final Logger LOG = LoggerFactory.getLogger(UnreadCountCacheService.class);

    /**
     * Key prefix shared by every cached unread counter. {@code v2} counts no chat messages or mentions,
     * so the counters cached before that change are never read again; they expire with their TTL.
     */
    private static final String KEY_PREFIX = "notifications:unread_count:v2:";

    /** Value written when a user's pending notifications are cleared in bulk. */
    private static final String ZERO = "0";

    /**
     * Lua script that decrements the counter without ever going below zero, executed atomically
     * so a read-then-write race can never produce a negative badge value.
     */
    private static final RedisScript<Long> DECREMENT_WITH_FLOOR = new DefaultRedisScript<>(
            "local v = tonumber(redis.call('GET', KEYS[1]) or '0') "
                    + "if v <= 0 then return 0 end "
                    + "redis.call('DECR', KEYS[1]) "
                    + "return v - 1",
            Long.class);

    /**
     * Lua script that increments the counter only when the key already exists, returning the
     * new value. A missing key means the cache was never warmed for that user (cold cache), in
     * which case this returns {@code nil} instead of creating a key seeded at {@code 1}: blindly
     * incrementing a cold cache would silently understate the real unread total kept in the
     * database. Callers are expected to fall back to a database recount in that case.
     */
    private static final RedisScript<Long> INCREMENT_IF_PRESENT = new DefaultRedisScript<>(
            "if redis.call('EXISTS', KEYS[1]) == 0 then return nil end "
                    + "return redis.call('INCR', KEYS[1])",
            Long.class);

    /** String-based Redis client. */
    private final StringRedisTemplate redisTemplate;

    /** Time-to-live applied to every cache write. */
    private final Duration ttl;

    /**
     * Creates the cache service.
     *
     * @param stringRedisTemplate string-based Redis client.
     * @param properties configurable TTL for cached counters.
     */
    public UnreadCountCacheService(final StringRedisTemplate stringRedisTemplate,
                                   final UnreadCountCacheProperties properties) {
        this.redisTemplate = stringRedisTemplate;
        this.ttl = properties.unreadTtl();
    }

    /**
     * Reads one user's cached unread count in a specific organization.
     *
     * @param organizationId caller organization.
     * @param userId owner user identifier.
     * @return cached count, or empty on a miss or Redis failure.
     */
    public Optional<Long> get(final UUID organizationId, final UUID userId) {
        String key = keyFor(organizationId, userId);
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null) {
                return Optional.empty();
            }
            return Optional.of(Long.parseLong(raw));
        } catch (NumberFormatException ex) {
            LOG.warn("Non-numeric unread-count cache value for user {}; dropping the key.", userId, ex);
            deleteQuietly(key, userId);
            return Optional.empty();
        } catch (DataAccessException ex) {
            logFailure("get", userId, ex);
            return Optional.empty();
        }
    }

    /**
     * Populates the unread counter for one user and organization.
     *
     * @param organizationId caller organization.
     * @param userId owner user identifier.
     * @param count unread count.
     */
    public void put(final UUID organizationId, final UUID userId, final long count) {
        try {
            redisTemplate.opsForValue().set(keyFor(organizationId, userId), Long.toString(count), ttl);
        } catch (DataAccessException ex) {
            logFailure("put", userId, ex);
        }
    }

    /**
     * Decrements the scoped unread counter, never below zero.
     *
     * @param organizationId caller organization.
     * @param userId owner user identifier.
     */
    public void decrement(final UUID organizationId, final UUID userId) {
        try {
            redisTemplate.execute(DECREMENT_WITH_FLOOR, List.of(keyFor(organizationId, userId)));
        } catch (DataAccessException ex) {
            logFailure("decrement", userId, ex);
        }
    }

    /**
     * Resets one user's unread counter in a specific organization.
     *
     * @param organizationId caller organization.
     * @param userId owner user identifier.
     */
    public void reset(final UUID organizationId, final UUID userId) {
        try {
            redisTemplate.opsForValue().set(keyFor(organizationId, userId), ZERO, ttl);
        } catch (DataAccessException ex) {
            logFailure("reset", userId, ex);
        }
    }

    /**
     * Increments a user's unread counter in one organization if its cache key is warm.
     *
     * @param organizationId caller organization.
     * @param userId owner user identifier.
     * @return new value for a warm cache, or empty on a cold cache or Redis failure.
     */
    public Optional<Long> increment(final UUID organizationId, final UUID userId) {
        try {
            String key = keyFor(organizationId, userId);
            Long updated = redisTemplate.execute(INCREMENT_IF_PRESENT, List.of(key));
            if (updated == null) {
                return Optional.empty();
            }
            redisTemplate.expire(key, ttl);
            return Optional.of(updated);
        } catch (DataAccessException ex) {
            logFailure("increment", userId, ex);
            return Optional.empty();
        }
    }

    private String keyFor(final UUID organizationId, final UUID userId) {
        return KEY_PREFIX + organizationId + ":" + userId;
    }

    /**
     * Drops a corrupt key. A second Redis failure while deleting is swallowed: the caller still
     * falls back to the database, and the next successful read overwrites the key.
     *
     * @param key cache key to delete.
     * @param userId user affected by the corrupt value.
     */
    private void deleteQuietly(final String key, final UUID userId) {
        try {
            redisTemplate.delete(key);
        } catch (DataAccessException ex) {
            logFailure("delete", userId, ex);
        }
    }

    /**
     * Logs a cache failure at WARN without propagating it; this is the core of the fail-open
     * contract shared by every public method above.
     *
     * @param operation name of the failed operation, for diagnostics.
     * @param userId user affected by the failure.
     * @param ex the Redis failure that was swallowed.
     */
    private void logFailure(final String operation, final UUID userId, final Exception ex) {
        LOG.warn("Redis unavailable during unread-count cache '{}' for user {}; falling back to the database.",
                operation, userId, ex);
    }
}
