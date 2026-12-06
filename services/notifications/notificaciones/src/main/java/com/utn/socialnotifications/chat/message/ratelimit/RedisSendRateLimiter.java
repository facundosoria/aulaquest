package com.utn.socialnotifications.chat.message.ratelimit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Fixed window limiter kept in Redis, so every replica of the service counts the same author and a
 * restart of one of them does not hand a flooder a fresh budget.
 *
 * <p><b>Why a fixed window.</b> One key per author and window, {@code INCR} on every attempt and an
 * {@code EXPIRE} only on the hit that created it. That is two commands and no read, so the cost of a
 * flood is paid in counters alone. The price is a burst of up to twice the limit across a window
 * boundary, which is acceptable here: the goal is to cap the pipeline, not to bill anybody by the
 * message.</p>
 *
 * <p><b>Why it fails open.</b> Redis holds nothing that cannot be rebuilt, so an unreachable Redis
 * must not become an outage of the whole send path: the send goes through, a warning says so and a
 * counter makes the blind spot visible. A {@link RateLimitedException} is raised only after Redis has
 * answered, never inside the guarded block.</p>
 *
 * <p>The key is the author id and the start of the window, nothing else. The text of a message is
 * never part of a key and is never stored by this class: a limit has to be countable without keeping
 * a copy of what the person wrote.</p>
 *
 * <p>Both counters carry no tag. A tag holding an author id would open a time series per person and
 * never close one, which is the same reason the fan-out counters are aggregate.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
@ConditionalOnProperty(name = "app.chat.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
public final class RedisSendRateLimiter implements SendRateLimiter {

    /** Prefix of the counter of one author inside one window. */
    public static final String KEY_PREFIX = "chat:rl:send:";

    /** Count {@code INCR} returns the first time a key is used, the hit that sets the expiry. */
    private static final long FIRST_HIT = 1L;

    /** Shortest window that can be counted, which also keeps the division below safe. */
    private static final long SHORTEST_WINDOW_SECONDS = 1L;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RedisSendRateLimiter.class);

    /** Redis client. */
    private final StringRedisTemplate redis;

    /** Settings of the limit. */
    private final RateLimitProperties settings;

    /** Clock that decides which window we are in. */
    private final Clock clock;

    /** Sends refused because the author was over the limit. */
    private final Counter rejected;

    /** Sends let through because the counter could not be asked. */
    private final Counter failed;

    /**
     * Creates the limiter.
     *
     * @param redisClient Redis client.
     * @param limit settings of the limit.
     * @param timeClock clock that decides which window we are in.
     * @param meters registry both counters are bound to.
     */
    public RedisSendRateLimiter(final StringRedisTemplate redisClient,
                                final RateLimitProperties limit,
                                final Clock timeClock,
                                final MeterRegistry meters) {
        this.redis = redisClient;
        this.settings = limit;
        this.clock = timeClock;
        this.rejected = Counter.builder("chat.message.ratelimit.rejected").register(meters);
        this.failed = Counter.builder("chat.message.ratelimit.failed").register(meters);
    }

    @Override
    public void acquire(final UUID authorId) {
        if (BroadcastRateLimiterBypass.isBypassed()) {
            return;
        }
        final long windowSeconds = windowSeconds();
        final long now = clock.instant().getEpochSecond();
        final long windowStart = now - Math.floorMod(now, windowSeconds);
        final Long counted;
        try {
            counted = countInThisWindow(authorId, windowStart, windowSeconds);
        } catch (RuntimeException redisDown) {
            LOGGER.warn("Rate limit unavailable; the send of author {} goes through", authorId, redisDown);
            failed.increment();
            return;
        }
        if (counted != null && counted > settings.max()) {
            rejected.increment();
            throw new RateLimitedException(windowStart + windowSeconds - now);
        }
    }

    /**
     * Counts one attempt of the author and gives the key its lifetime when it is the first one.
     *
     * @param authorId who is sending.
     * @param windowStart second the current window started at.
     * @param windowSeconds length of the window.
     * @return how many attempts the window already holds, null when Redis answered nothing.
     */
    private Long countInThisWindow(final UUID authorId, final long windowStart, final long windowSeconds) {
        final String key = KEY_PREFIX + authorId + ":" + windowStart;
        final Long counted = redis.opsForValue().increment(key);
        if (counted != null && counted == FIRST_HIT) {
            redis.expire(key, Duration.ofSeconds(windowSeconds));
        }
        return counted;
    }

    /**
     * The configured window, never shorter than one second so that it can be divided by.
     *
     * @return length of the window in seconds.
     */
    private long windowSeconds() {
        return Math.max(SHORTEST_WINDOW_SECONDS, settings.window().toSeconds());
    }
}

