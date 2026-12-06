package com.utn.socialnotifications.chat.live;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Whether somebody has the application open, regardless of which chat they are looking at.
 *
 * <p>{@link ChatPresence} answers a different question: who is in <em>this</em> room. That one is a
 * sorted set per channel, because a room has to drop whoever stopped renewing. This one is a single
 * key per person that simply expires, which is exactly what the story asks for: closing the
 * application or losing the connection takes somebody offline within the window, with nothing to
 * delete and no history kept (HU3/18).</p>
 *
 * <p>One key per person is also what makes the batch read cheap: asking about fifty people is one
 * {@code MGET}, not fifty lookups, and the chat list asks on every render.</p>
 *
 * <p>A query answers {@link Optional#empty()} when Redis could not be reached, and never an empty
 * set in that case: the story forbids reporting a state that was never read, so "no data" and
 * "nobody online" have to stay apart.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatUserPresence {

    /** Key prefix of the per-person presence. */
    public static final String KEY_PREFIX = "chat:presence:user:";

    /** How long a renewal keeps somebody online, the same window the per-channel presence uses. */
    public static final Duration WINDOW = ChatPresence.WINDOW;

    /** Value stored under the key. Only its presence matters. */
    private static final String PRESENT = "1";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatUserPresence.class);

    /** Redis. */
    private final StringRedisTemplate redisTemplate;

    /** Breaker that keeps a Redis outage from reaching the chat. */
    private final ChatRedisGuard guard;

    /**
     * Creates the presence layer.
     *
     * @param redis Redis template.
     * @param redisGuard breaker shared by the live chat components.
     */
    public ChatUserPresence(final StringRedisTemplate redis, final ChatRedisGuard redisGuard) {
        this.redisTemplate = redis;
        this.guard = redisGuard;
    }

    /**
     * Reports that somebody has the application open, now.
     *
     * <p>Called when a session connects and on every frame it sends afterwards, heartbeats
     * included. Nothing is scheduled: when the frames stop, the key expires on its own.</p>
     *
     * @param userId person who is online.
     */
    public void markOnline(final UUID userId) {
        if (!guard.allow()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + userId, PRESENT, WINDOW);
            guard.success();
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; the presence of {} will expire on its own", userId, ex);
        }
    }

    /**
     * Reads which of these people are online, in one call.
     *
     * @param userIds people to ask about.
     * @return the ones online, or empty when Redis could not answer.
     */
    public Optional<Set<UUID>> onlineAmong(final Collection<UUID> userIds) {
        if (userIds.isEmpty()) {
            return Optional.of(Set.of());
        }
        if (!guard.allow()) {
            return Optional.empty();
        }
        // Fixed order, so the answers can be zipped back onto the people they belong to.
        final List<UUID> asked = List.copyOf(userIds);
        final List<String> keys = asked.stream().map(userId -> KEY_PREFIX + userId).toList();
        try {
            final List<String> answers = redisTemplate.opsForValue().multiGet(keys);
            guard.success();
            if (answers == null) {
                return Optional.empty();
            }
            return Optional.of(onlineOf(asked, answers));
        } catch (RuntimeException ex) {
            guard.failure();
            LOGGER.warn("Redis unavailable; reporting no presence data for {} people", asked.size(), ex);
            return Optional.empty();
        }
    }

    /**
     * Keeps the people whose key was there.
     *
     * @param asked people asked about, in the order they were asked.
     * @param answers values Redis returned, aligned with them.
     * @return the people who are online.
     */
    private Set<UUID> onlineOf(final List<UUID> asked, final List<String> answers) {
        final Set<UUID> online = new LinkedHashSet<>();
        for (int position = 0; position < asked.size() && position < answers.size(); position++) {
            if (answers.get(position) != null) {
                online.add(asked.get(position));
            }
        }
        return online;
    }
}
