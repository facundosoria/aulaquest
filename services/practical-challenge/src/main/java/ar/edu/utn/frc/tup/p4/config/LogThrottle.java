package ar.edu.utn.frc.tup.p4.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Decides whether a log line that can repeat many times, such as one per retry of a public endpoint, is written at
 * full detail again. A key is allowed once per time window, and the number of remembered keys is bounded, so the
 * memory used cannot grow with the variety of keys. It is thread safe.
 *
 * <p>The caller decides what to do with a repeat, typically log it at a lower level.
 */
@SuppressWarnings("PMD.CommentSize")
public final class LogThrottle {

    /** The fewest keys a throttle can remember. */
    private static final int MIN_KEYS = 1;

    /** Last allowed instant of each key in nanoseconds of the clock, in insertion order. */
    private final Map<String, Long> lastAllowed;

    /** Length of the window of a key in nanoseconds. */
    private final long windowNanos;

    /** Monotonic clock in nanoseconds. */
    private final LongSupplier nanoClock;

    /**
     * Creates a throttle on the system clock.
     * @param window how long a key stays quiet after it was allowed
     * @param maxKeys the largest number of keys remembered; the oldest is forgotten first
     */
    public LogThrottle(Duration window, int maxKeys) {
        this(window, maxKeys, System::nanoTime);
    }

    /**
     * Creates a throttle on an explicit clock.
     * @param window how long a key stays quiet after it was allowed
     * @param maxKeys the largest number of keys remembered; the oldest is forgotten first
     * @param clock monotonic clock in nanoseconds
     */
    public LogThrottle(Duration window, int maxKeys, LongSupplier clock) {
        if (maxKeys < MIN_KEYS) {
            throw new IllegalArgumentException("maxKeys must be positive");
        }
        this.windowNanos = window.toNanos();
        this.nanoClock = clock;
        this.lastAllowed = new LinkedHashMap<>() {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > maxKeys;
            }
        };
    }

    /**
     * Tells whether the key may be logged at full detail now, and starts its window when it may.
     * @param key what identifies the repeated line
     * @return true for the first call of a key and for the first call after its window elapsed
     */
    public boolean allow(String key) {
        long now = nanoClock.getAsLong();
        synchronized (lastAllowed) {
            Long last = lastAllowed.remove(key);
            if (last != null && now - last < windowNanos) {
                lastAllowed.put(key, last);
                return false;
            }
            lastAllowed.put(key, now);
            return true;
        }
    }
}
