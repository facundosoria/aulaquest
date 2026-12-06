package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Bounds the two deterministic WARNs of the Cursos membership lookup (US-8067
 * T02): the Gateway rejection and the Cursos scope refusal. They repeat for as
 * long as a configuration fault lasts, so the first occurrence of a kind is a
 * WARN, the following ones inside {@code warn-interval-minutes} are written at
 * DEBUG with the same text and counted, and the next WARN carries
 * {@code suppressed={n}} when at least one occurrence was suppressed. The
 * window is per kind and per instance, never per cohort, status or type.
 *
 * <p>The state of a kind is one immutable {@code (nextWarnAt, suppressed)}
 * value in a single {@link AtomicReference}, changed only by compare-and-set:
 * deciding between WARN and DEBUG and taking or resetting the count are one
 * atomic step, so under concurrency exactly one WARN opens a window and no
 * occurrence is lost or counted twice. The line is written after the swap.</p>
 *
 * <p>Time comes from a monotonic ticker in nanoseconds (compared by
 * subtraction, which is safe on overflow). With the breaker flag off every
 * occurrence is the plain WARN of T01. It is not a Spring bean and is not
 * shared: each client owns one.</p>
 */
final class CourseWarningThrottle {

    /**
     * Suffix appended to the text of a WARN that reports suppressed lines.
     */
    private static final String SUPPRESSED_SUFFIX = ", suppressed={}";

    /**
     * Whether the throttle is active; off, every occurrence is a plain WARN.
     */
    private final boolean enabled;

    /**
     * Length of a window in nanoseconds.
     */
    private final long intervalNanos;

    /**
     * Monotonic clock in nanoseconds.
     */
    private final LongSupplier ticker;

    /**
     * Logger the lines are written to: the client's, so one category covers
     * every line of the lookup.
     */
    private final Logger logger;

    /**
     * One reference per kind, filled at construction and never changed.
     */
    private final Map<Kind, AtomicReference<Window>> windows;

    /**
     * The deterministic WARNs that are bounded; each has its own window.
     */
    enum Kind {

        /**
         * The Gateway refused the call with a problem type of its catalog.
         */
        GATEWAY_REJECTION,

        /**
         * Cursos refused the call because the service lacks the scope.
         */
        SCOPE_REFUSAL
    }

    /**
     * State of one kind, immutable so that a compare-and-set swaps it whole.
     *
     * @param nextWarnAt tick at which the next WARN may be written
     * @param suppressed occurrences written at DEBUG since the last WARN
     */
    private record Window(long nextWarnAt, long suppressed) {

        /**
         * Tells whether an occurrence at the given tick opens a new window.
         * The subtraction keeps the comparison correct if the ticker wraps.
         *
         * @param now current tick
         * @return {@code true} when the interval has elapsed, exactly one
         *         interval later included
         */
        boolean isDue(long now) {
            return now - nextWarnAt >= 0;
        }

        /**
         * The window that starts with a WARN at the given tick.
         *
         * @param now current tick
         * @param length length of a window in nanoseconds
         * @return a window with no suppressed occurrence
         */
        static Window openedAt(long now, long length) {
            return new Window(now + length, 0);
        }

        /**
         * The same window after one more suppressed occurrence.
         *
         * @return a window with the count increased by one
         */
        Window withOneMore() {
            return new Window(nextWarnAt, suppressed + 1);
        }
    }

    CourseWarningThrottle(CourseClientProperties settings, LongSupplier clock, Logger target) {
        this.enabled = settings.isBreakerEnabled();
        this.intervalNanos = TimeUnit.MINUTES.toNanos(settings.getWarnIntervalMinutes());
        this.ticker = clock;
        this.logger = target;
        Window first = new Window(clock.getAsLong(), 0);
        this.windows = Collections.unmodifiableMap(new EnumMap<>(Map.of(
                Kind.GATEWAY_REJECTION, new AtomicReference<>(first),
                Kind.SCOPE_REFUSAL, new AtomicReference<>(first))));
    }

    /**
     * Writes one occurrence of a kind: a WARN when it opens a window, DEBUG
     * otherwise. The arguments are those of the T01 line, so the secrecy of
     * the line does not change.
     *
     * @param kind which deterministic WARN this is
     * @param format SLF4J text of the T01 line
     * @param arguments values of the placeholders, never a throwable
     */
    void warn(Kind kind, String format, Object... arguments) {
        if (!enabled) {
            logger.warn(format, arguments);
            return;
        }
        AtomicReference<Window> window = windows.get(kind);
        while (true) {
            Window seen = window.get();
            long now = ticker.getAsLong();
            boolean opensWindow = seen.isDue(now);
            Window next = opensWindow ? Window.openedAt(now, intervalNanos) : seen.withOneMore();
            if (window.compareAndSet(seen, next)) {
                write(opensWindow, seen.suppressed(), format, arguments);
                return;
            }
        }
    }

    /**
     * Writes the line once the swap succeeded.
     *
     * @param warn whether the occurrence opened a window
     * @param suppressed count taken from the window that just closed
     * @param format SLF4J text of the T01 line
     * @param arguments values of the placeholders
     */
    private void write(boolean warn, long suppressed, String format, Object... arguments) {
        if (!warn) {
            logger.debug(format, arguments);
        } else if (suppressed > 0) {
            Object[] counted = Arrays.copyOf(arguments, arguments.length + 1);
            counted[arguments.length] = suppressed;
            logger.warn(format + SUPPRESSED_SUFFIX, counted);
        } else {
            logger.warn(format, arguments);
        }
    }
}
