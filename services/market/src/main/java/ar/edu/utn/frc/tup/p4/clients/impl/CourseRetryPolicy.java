package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Retry decisions of the Cursos membership GET (US-8067 T01): which
 * failures are transient, whether a retry still fits in the deadline, how
 * long to wait before it and how that wait ends. The client keeps the HTTP
 * call, the 403/404 meaning and the logging; this class only decides.
 *
 * <p>Time comes from a monotonic ticker in nanoseconds and the wait from a
 * {@link Sleeper}, both injected so tests never sleep. It is not a Spring
 * bean and is not shared. The circuit breaker does not reuse
 * {@link #isRetryable(Throwable)}: it has its own failure classifier.</p>
 */
final class CourseRetryPolicy {

    /**
     * Ratio between the upper and the lower bound of the wait: the wait is
     * drawn uniformly in {@code [backoff, JITTER_FACTOR x backoff)}.
     */
    private static final int JITTER_FACTOR = 2;

    /**
     * Source of the lookup properties (attempt maximum, backoff, read timeout
     * and deadline).
     */
    private final CourseClientProperties properties;

    /**
     * Monotonic clock in nanoseconds.
     */
    private final LongSupplier ticker;

    /**
     * Waiter used between two attempts.
     */
    private final Sleeper sleeper;

    /**
     * Waits for a given time; the only blocking call of the policy.
     */
    @FunctionalInterface
    interface Sleeper {

        /**
         * Blocks the calling thread.
         *
         * @param delay how long to wait
         * @throws InterruptedException when the thread is interrupted
         */
        void sleep(Duration delay) throws InterruptedException;
    }

    CourseRetryPolicy(CourseClientProperties settings, LongSupplier clock, Sleeper waiter) {
        this.properties = settings;
        this.ticker = clock;
        this.sleeper = waiter;
    }

    /**
     * Whether a failed attempt may be retried: a connection error, or a
     * {@code 5xx} reply without a {@code Retry-After} header. Anything else
     * is final.
     *
     * @param failure what the attempt threw
     * @return {@code true} when the failure is transient
     */
    static boolean isRetryable(Throwable failure) {
        if (failure instanceof ResourceAccessException) {
            return true;
        }
        if (failure instanceof HttpStatusCodeException reply) {
            HttpHeaders headers = reply.getResponseHeaders();
            return reply.getStatusCode().is5xxServerError()
                    && (headers == null || !headers.containsHeader(HttpHeaders.RETRY_AFTER));
        }
        return false;
    }

    long now() {
        return ticker.getAsLong();
    }

    /**
     * Decides whether to retry and how long to wait first. In this order:
     * the attempt cap (the smaller of {@code attemptCap} and the configured
     * maximum; the clock is not read once it is reached), the eligibility
     * of the failure, and the deadline gate
     * {@code elapsed + delay + readTimeout <= deadline} in nanoseconds,
     * inclusive. The gate only decides whether a retry <em>starts</em>; it
     * never cuts a running attempt.
     *
     * @param failure what the last attempt threw
     * @param attemptsMade attempts made so far, at least 1
     * @param startedAt reading of {@link #now()} before the first attempt
     * @param attemptCap attempts this lookup may make; it can only tighten
     *        the configured maximum, never raise it
     * @return the wait before the retry, or empty when the lookup ends here
     */
    Optional<Duration> retryDelay(Throwable failure, int attemptsMade, long startedAt, int attemptCap) {
        if (attemptsMade >= Math.min(attemptCap, properties.getRetryMaxAttempts()) || !isRetryable(failure)) {
            return Optional.empty();
        }
        Duration delay = drawDelay();
        long needed = now() - startedAt + delay.toNanos() + toNanos(properties.getReadTimeoutMs());
        return needed <= toNanos(properties.getRetryDeadlineMs()) ? Optional.of(delay) : Optional.empty();
    }

    /**
     * Waits before the retry. A zero wait returns at once; an interrupt
     * restores the thread's flag and ends the retry.
     *
     * @param delay wait chosen by {@link #retryDelay(Throwable, int, long, int)}
     * @return {@code true} to make the next attempt, {@code false} when
     *         the wait was interrupted
     */
    boolean pause(Duration delay) {
        if (delay.isZero()) {
            return true;
        }
        try {
            sleeper.sleep(delay);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private Duration drawDelay() {
        long backoffMs = properties.getRetryBackoffMs();
        if (backoffMs == 0) {
            return Duration.ZERO;
        }
        return Duration.ofMillis(ThreadLocalRandom.current().nextLong(backoffMs, JITTER_FACTOR * backoffMs));
    }

    private static long toNanos(long millis) {
        return TimeUnit.MILLISECONDS.toNanos(millis);
    }
}
