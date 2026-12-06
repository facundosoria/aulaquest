package com.utn.socialnotifications.chat.live;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Reports chat Redis without taking the process down.
 *
 * <p>{@code DEGRADED} is not in the actuator status order, so the aggregate stays {@code UP} while
 * this component says the cache is gone. The stock Redis indicator is disabled for the same reason:
 * it would report {@code DOWN} and flip the whole service.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChatRedisHealthIndicator implements HealthIndicator {

    /** Status shown on this component when Redis cannot be reached. */
    static final Status CACHE_DEGRADED = new Status("DEGRADED");

    /** Cache connection. */
    private final StringRedisTemplate redis;

    /**
     * Creates the indicator.
     *
     * @param redisTemplate cache connection.
     */
    public ChatRedisHealthIndicator(final StringRedisTemplate redisTemplate) {
        this.redis = redisTemplate;
    }

    /**
     * Pings Redis. A connection failure or a timeout answers {@code DEGRADED}, never throws.
     *
     * @return up when Redis answers, degraded when it does not.
     */
    @Override
    public Health health() {
        try {
            String pong = redis.execute((RedisCallback<String>) RedisConnection::ping);
            if (pong == null) {
                return degraded();
            }
            return Health.up().build();
        } catch (DataAccessException ex) {
            return degraded();
        }
    }

    private static Health degraded() {
        return Health.status(CACHE_DEGRADED).withDetail("redis", "unavailable").build();
    }
}
