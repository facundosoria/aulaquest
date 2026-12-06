package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window attempt protection of the bootstrap exchange. It
 * counts every attempt of a source and every attempt of the whole instance, so
 * a brute force is slowed down both per source and globally. The memory is
 * bounded: tracked sources retain their buckets, and sources beyond the bound
 * share one overflow bucket.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitExchangeAttemptLimiter {

    /** Sources tracked at most; further ones share the overflow bucket. */
    static final int MAX_SOURCES = 10_000;

    /** Key of the bucket the sources beyond the bound share. */
    static final String OVERFLOW = "overflow";

    /** Attempts of each source inside the window, oldest first. */
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    /** Attempts of every source together inside the window, oldest first. */
    private final Deque<Instant> global = new ArrayDeque<>();

    /** Attempts one source may make inside the window. */
    private final int maxPerSource;

    /** Attempts every source together may make inside the window. */
    private final int maxGlobal;

    /** Length of the window. */
    private final Duration window;

    /** Time source. */
    private final Clock clock;

    /** Guards the per-source and the global windows together. */
    private final Object lock = new Object();

    /**
     * Creates the limiter from the module configuration.
     * @param properties module configuration
     * @param timeSource time source
     */
    public TeacherGitExchangeAttemptLimiter(TeacherGitCredentialProperties properties, Clock timeSource) {
        this.maxPerSource = properties.exchange().maxAttemptsPerSource();
        this.maxGlobal = properties.exchange().maxAttemptsGlobal();
        this.window = properties.exchange().window();
        this.clock = timeSource;
    }

    /**
     * Counts an exchange attempt of a source and refuses it when a limit is
     * exceeded. A refused attempt is not counted, so waiting the advised time
     * is enough.
     * @param source the source, normally its address
     * @throws TeacherGitExchangeRateLimitedException when the source or the instance is over the limit
     */
    public void acquire(String source) {
        Instant now = clock.instant();
        Instant windowStart = now.minus(window);
        synchronized (lock) {
            evict(global, windowStart);
            Deque<Instant> sourceAttempts = bucket(source);
            evict(sourceAttempts, windowStart);
            long retryAfter = retryAfter(sourceAttempts, global, now);
            if (retryAfter > 0) {
                throw new TeacherGitExchangeRateLimitedException(retryAfter);
            }
            global.addLast(now);
            sourceAttempts.addLast(now);
        }
    }

    private long retryAfter(Deque<Instant> sourceAttempts, Deque<Instant> globalAttempts, Instant now) {
        long retryAfter = 0;
        if (sourceAttempts.size() >= maxPerSource) {
            retryAfter = secondsUntil(sourceAttempts.peekFirst().plus(window), now);
        }
        if (globalAttempts.size() >= maxGlobal) {
            retryAfter = Math.max(retryAfter, secondsUntil(globalAttempts.peekFirst().plus(window), now));
        }
        return retryAfter;
    }

    private Deque<Instant> bucket(String source) {
        return attempts.computeIfAbsent(keyFor(source), key -> new ArrayDeque<>());
    }

    private String keyFor(String source) {
        return attempts.size() >= MAX_SOURCES && !attempts.containsKey(source) ? OVERFLOW : source;
    }

    private static void evict(Deque<Instant> deque, Instant windowStart) {
        while (!deque.isEmpty() && !deque.peekFirst().isAfter(windowStart)) {
            deque.pollFirst();
        }
    }

    private static long secondsUntil(Instant moment, Instant now) {
        Duration wait = Duration.between(now, moment);
        long seconds = wait.getSeconds() + (wait.getNano() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
