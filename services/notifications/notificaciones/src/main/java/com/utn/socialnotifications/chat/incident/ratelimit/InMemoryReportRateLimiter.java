package com.utn.socialnotifications.chat.incident.ratelimit;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Thread-safe sliding window rate limiter for user message reports (HU 5/3 - T03).
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.LawOfDemeter"})
public final class InMemoryReportRateLimiter implements ReportRateLimiter {

    /** Maximum allowed reports per user in the sliding window. */
    private final int maxReports;

    /** Window duration in seconds. */
    private final long windowSeconds;

    /** Clock used to evaluate timestamps. */
    private final Clock clock;

    /** Timestamps of recent reports per user. */
    private final Map<UUID, Deque<Instant>> userTimestamps = new ConcurrentHashMap<>();

    /**
     * Constructs the rate limiter with configurable limits.
     *
     * @param maxPerWindow maximum reports per window.
     * @param windowSecs window duration in seconds.
     * @param timeClock clock source.
     */
    @Autowired
    public InMemoryReportRateLimiter(
            @Value("${app.chat.report.rate-limit.max-per-window:5}") final int maxPerWindow,
            @Value("${app.chat.report.rate-limit.window-seconds:60}") final long windowSecs,
            final Clock timeClock) {
        this.maxReports = maxPerWindow;
        this.windowSeconds = windowSecs;
        this.clock = Objects.requireNonNull(timeClock, "timeClock must not be null");
    }

    /**
     * Convenience constructor with default system clock.
     *
     * @param maxPerWindow maximum reports per window.
     * @param windowSecs window duration in seconds.
     */
    public InMemoryReportRateLimiter(final int maxPerWindow, final long windowSecs) {
        this(maxPerWindow, windowSecs, Clock.systemUTC());
    }

    @Override
    public void acquire(final UUID reporterId) {
        if (reporterId == null) {
            return;
        }

        final Instant now = clock.instant();
        final Instant windowStart = now.minusSeconds(windowSeconds);

        userTimestamps.compute(reporterId, (key, queue) -> {
            final Deque<Instant> timestamps = queue == null ? new ArrayDeque<>() : queue;

            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= maxReports) {
                final Instant oldest = timestamps.peekFirst();
                final long elapsed = now.getEpochSecond() - oldest.getEpochSecond();
                final long retryAfter = Math.max(1, windowSeconds - elapsed);
                throw new RateLimitedException(retryAfter);
            }

            timestamps.addLast(now);
            return timestamps;
        });
    }

    /**
     * Resets rate limiter memory (useful for testing).
     */
    public void reset() {
        userTimestamps.clear();
    }
}
