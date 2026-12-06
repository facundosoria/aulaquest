package com.utn.socialnotifications.chat.incident.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link InMemoryReportRateLimiter} (HU 5/3 - T03).
 */
@DisplayName("HU 5/3 / T03 — InMemoryReportRateLimiter Test Suite")
class InMemoryReportRateLimiterTest {

    private static final int MAX_PER_WINDOW = 3;
    private static final long WINDOW_SECONDS = 60;

    @Test
    @DisplayName("Acquires successfully up to limit within window")
    void allowsReportsUpToLimit() {
        InMemoryReportRateLimiter limiter = new InMemoryReportRateLimiter(MAX_PER_WINDOW, WINDOW_SECONDS);
        UUID userId = UUID.randomUUID();

        for (int i = 0; i < MAX_PER_WINDOW; i++) {
            assertDoesNotThrow(() -> limiter.acquire(userId));
        }
    }

    @Test
    @DisplayName("Throws RateLimitedException when exceeding maximum reports in window")
    void throwsRateLimitedWhenExceedingQuota() {
        InMemoryReportRateLimiter limiter = new InMemoryReportRateLimiter(MAX_PER_WINDOW, WINDOW_SECONDS);
        UUID userId = UUID.randomUUID();

        for (int i = 0; i < MAX_PER_WINDOW; i++) {
            limiter.acquire(userId);
        }

        RateLimitedException ex = assertThrows(RateLimitedException.class, () -> limiter.acquire(userId));
        assertThat(ex.retryAfterSeconds()).isPositive();
        assertThat(ex.retryAfterSeconds()).isLessThanOrEqualTo(WINDOW_SECONDS);
    }

    @Test
    @DisplayName("Resets quota once window elapses")
    void resetsQuotaAfterWindowPasses() {
        Instant t0 = Instant.parse("2026-10-17T12:00:00Z");
        MutableTestClock clock = new MutableTestClock(t0, ZoneId.of("UTC"));
        InMemoryReportRateLimiter limiter = new InMemoryReportRateLimiter(MAX_PER_WINDOW, WINDOW_SECONDS, clock);
        UUID userId = UUID.randomUUID();

        for (int i = 0; i < MAX_PER_WINDOW; i++) {
            limiter.acquire(userId);
        }
        assertThrows(RateLimitedException.class, () -> limiter.acquire(userId));

        // Advance past 60s window
        clock.setInstant(t0.plusSeconds(WINDOW_SECONDS + 5));

        assertDoesNotThrow(() -> limiter.acquire(userId));
    }

    @Test
    @DisplayName("Handles null reporterId gracefully")
    void handlesNullReporterIdGracefully() {
        InMemoryReportRateLimiter limiter = new InMemoryReportRateLimiter(MAX_PER_WINDOW, WINDOW_SECONDS);
        assertDoesNotThrow(() -> limiter.acquire(null));
    }

    private static final class MutableTestClock extends Clock {
        private Instant currentInstant;
        private final ZoneId zone;

        MutableTestClock(final Instant initialInstant, final ZoneId zone) {
            this.currentInstant = initialInstant;
            this.zone = zone;
        }

        void setInstant(final Instant instant) {
            this.currentInstant = instant;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return new MutableTestClock(currentInstant, zone);
        }

        @Override
        public Instant instant() {
            return currentInstant;
        }
    }
}
