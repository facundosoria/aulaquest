package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sliding-window rate limiter kept in memory: every accepted key counts, so a burst
 * is slowed down whether or not the attempts succeed. One instance lives per JVM, so
 * with several replicas each one counts on its own; {@link JdbcSlidingWindowRateLimiter}
 * is the shared counterpart.
 *
 * <p>The memory is bounded: an idle key is forgotten, and once too many keys are
 * tracked the new ones share one bucket instead of growing the map.
 */
@SuppressWarnings("PMD.CommentSize")
public class SlidingWindowRateLimiter implements SlidingWindowCounter {

    /** Keys tracked at most; further ones share the overflow bucket. */
    static final int MAX_SOURCES = 10_000;

    /** Key of the bucket the keys beyond the bound share. */
    static final String OVERFLOW = "overflow";

    /** Requests of each key inside the window, oldest first. */
    private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();

    /** Requests one key may make inside the window. */
    private final int maxRequests;

    /** Length of the window. */
    private final Duration window;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the limiter.
     *
     * @param requestsPerWindow requests one key may make inside the window
     * @param windowLength length of the window
     * @param timeSource time source
     */
    public SlidingWindowRateLimiter(int requestsPerWindow, Duration windowLength, Clock timeSource) {
        this.maxRequests = requestsPerWindow;
        this.window = windowLength;
        this.clock = timeSource;
    }

    /**
     * Counts a request of a key and refuses it when the key is over the limit.
     * A refused request does not count, so waiting the advised time is enough.
     *
     * @param key the key to count, normally a source address or a session id
     * @throws SourceRateLimitedException when the key made too many requests
     */
    @Override
    public void acquire(String key) {
        Instant now = clock.instant();
        Instant windowStart = now.minus(window);
        AtomicLong retryAfter = new AtomicLong();
        hits.compute(keyFor(key), (bucket, recent) -> {
            Deque<Instant> inWindow = recent == null ? new ArrayDeque<>() : recent;
            while (!inWindow.isEmpty() && !inWindow.peekFirst().isAfter(windowStart)) {
                inWindow.pollFirst();
            }
            if (inWindow.size() >= maxRequests) {
                retryAfter.set(secondsUntil(inWindow.peekFirst().plus(window), now));
            } else {
                inWindow.addLast(now);
            }
            return inWindow;
        });
        if (retryAfter.get() > 0) {
            throw new SourceRateLimitedException(retryAfter.get());
        }
    }

    /**
     * {@inheritDoc}
     * A key beyond the bound gives back from the overflow bucket it was counted in.
     */
    @Override
    public void release(String key) {
        String bucket = hits.containsKey(key) ? key : OVERFLOW;
        hits.computeIfPresent(bucket, (name, recent) -> {
            recent.pollLast();
            return recent;
        });
    }

    /** Forgets the keys that made no request inside the window. */
    @Override
    public void evictIdle() {
        Instant windowStart = clock.instant().minus(window);
        hits.replaceAll((key, recent) -> {
            while (!recent.isEmpty() && !recent.peekFirst().isAfter(windowStart)) {
                recent.pollFirst();
            }
            return recent;
        });
        hits.values().removeIf(Deque::isEmpty);
    }

    /**
     * Gives how many keys are tracked.
     *
     * @return the number of keys with a request inside the window, or not yet evicted
     */
    @Override
    public int trackedKeys() {
        return hits.size();
    }

    private String keyFor(String source) {
        return hits.size() >= MAX_SOURCES && !hits.containsKey(source) ? OVERFLOW : source;
    }

    /**
     * Whole seconds from now until a moment, at least one, as a {@code Retry-After} value.
     * @param moment when the oldest request of the window leaves it
     * @param now the current moment
     * @return the seconds to wait, rounded up and never below one
     */
    static long secondsUntil(Instant moment, Instant now) {
        Duration wait = Duration.between(now, moment);
        long seconds = wait.getSeconds() + (wait.getNano() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
