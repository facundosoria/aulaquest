package com.utn.socialnotifications.chat.live;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Who is in a channel right now, shared between replicas.
 *
 * <p>Presence is the one thing in this module with no source of truth behind it: it has no history,
 * nobody can ask what it was yesterday, and reporting nobody is a correct answer. That is what makes
 * it safe to keep only in Redis.</p>
 *
 * <p><b>Why a sorted set.</b> Each member is scored with the second it was last renewed, so a read
 * ignores anybody older than the window and one session expires on its own without any scheduled
 * cleanup, which is CA3. A plain set could not do that: it expires as a whole, so one member
 * renewing the key would keep every other member alive with it. The read also prunes what it
 * ignored, which keeps the set from growing with people who left a busy channel.</p>
 *
 * <p>The window is longer than two heartbeats and shorter than three. A session that vanishes without
 * saying so (network lost, process killed) stops renewing, and presence is then accurate to within
 * the window. A session that ends or unsubscribes cleanly leaves at once instead of waiting it out.</p>
 *
 * <p><b>Several sessions of one person.</b> The sorted set holds one member per person, so leaving
 * from one session must not remove somebody who still has the channel open in another one (phone and
 * laptop, possibly on different replicas). Each (channel, person) therefore also has a small Redis set
 * of the session identifiers that are in it, expiring with the same window and renewed with every
 * frame. A session leaving removes only its own identifier, and the person leaves the sorted set only
 * when no identifier is left.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatPresence {

    /** Prefix of the presence set of one channel. */
    public static final String KEY_PREFIX = "chat:presence:";

    /** Prefix of the set of sessions a person has open in one channel; followed by channel and person. */
    static final String SESSIONS_KEY_PREFIX = KEY_PREFIX + "sessions:";

    /** How long a renewal keeps somebody present: two heartbeats of 25 s plus margin. */
    public static final Duration WINDOW = Duration.ofSeconds(60);

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatPresence.class);

    /** Redis client. */
    private final StringRedisTemplate redisTemplate;

    /** Skips Redis after a run of failures. */
    private final ChatRedisGuard guard;

    /**
     * Creates the presence layer.
     *
     * @param redis Redis client.
     * @param redisGuard skips Redis after a run of failures.
     */
    public ChatPresence(final StringRedisTemplate redis, final ChatRedisGuard redisGuard) {
        this.redisTemplate = redis;
        this.guard = redisGuard;
    }

    /**
     * Reports that somebody is in a channel, now. Called when they subscribe and on every frame
     * their session sends afterwards, heartbeats included.
     *
     * @param channelId channel identifier.
     * @param userId person in the channel.
     * @param sessionId WebSocket session that reports them, so other sessions of the same person are
     *     not mistaken for it when it leaves.
     */
    public void markPresent(final UUID channelId, final UUID userId, final String sessionId) {
        if (!guard.allow()) {
            return;
        }
        final String key = KEY_PREFIX + channelId;
        final String sessionsKey = sessionsKey(channelId, userId);
        try {
            redisTemplate.opsForSet().add(sessionsKey, sessionId);
            redisTemplate.expire(sessionsKey, WINDOW);
            redisTemplate.opsForZSet().add(key, userId.toString(), now());
            redisTemplate.expire(key, WINDOW);
            guard.success();
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; presence of the channel will read empty", ex);
        }
    }

    /**
     * Takes a session out of a channel now, when it unsubscribed from it or ended. The person leaves
     * the channel only when no other session of theirs is still in it.
     *
     * @param channelId channel identifier.
     * @param userId person who left the channel.
     * @param sessionId WebSocket session that left.
     */
    public void markAbsent(final UUID channelId, final UUID userId, final String sessionId) {
        if (!guard.allow()) {
            return;
        }
        final String sessionsKey = sessionsKey(channelId, userId);
        try {
            redisTemplate.opsForSet().remove(sessionsKey, sessionId);
            final Long remaining = redisTemplate.opsForSet().size(sessionsKey);
            if (remaining == null || remaining <= 0) {
                redisTemplate.opsForZSet().remove(KEY_PREFIX + channelId, userId.toString());
            }
            guard.success();
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; the person leaves the channel when the window ends", ex);
        }
    }

    /**
     * Answers whether one person is in a channel, with a single read and no pruning.
     *
     * @param channelId channel identifier.
     * @param userId person asked about.
     * @return true when they renewed inside the window; false when not, or when Redis is unreachable.
     */
    public boolean isPresent(final UUID channelId, final UUID userId) {
        if (!guard.allow()) {
            return false;
        }
        try {
            final Double seen = redisTemplate.opsForZSet().score(KEY_PREFIX + channelId, userId.toString());
            guard.success();
            return seen != null && seen >= now() - WINDOW.toSeconds();
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; reporting the person absent from the channel", ex);
            return false;
        }
    }

    /**
     * Reads who is in a channel, dropping and pruning whoever stopped renewing.
     *
     * @param channelId channel identifier.
     * @return the people present, empty when Redis is unreachable.
     */
    public Set<UUID> present(final UUID channelId) {
        if (!guard.allow()) {
            return Set.of();
        }
        final String key = KEY_PREFIX + channelId;
        final double oldestAllowed = now() - WINDOW.toSeconds();
        try {
            redisTemplate.opsForZSet().removeRangeByScore(key, Double.NEGATIVE_INFINITY, oldestAllowed);
            final Set<String> present = redisTemplate.opsForZSet()
                    .rangeByScore(key, oldestAllowed, Double.POSITIVE_INFINITY);
            guard.success();
            return present == null ? Set.of() : present.stream().map(UUID::fromString).collect(Collectors.toSet());
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; reporting an empty channel", ex);
            return Set.of();
        }
    }

    /**
     * Key of the sessions a person has open in a channel.
     *
     * @param channelId channel identifier.
     * @param userId person in the channel.
     * @return the Redis key.
     */
    private String sessionsKey(final UUID channelId, final UUID userId) {
        return SESSIONS_KEY_PREFIX + channelId + ":" + userId;
    }

    /**
     * The instant a renewal is scored with.
     *
     * @return the current epoch second.
     */
    private double now() {
        return Instant.now().getEpochSecond();
    }
}
