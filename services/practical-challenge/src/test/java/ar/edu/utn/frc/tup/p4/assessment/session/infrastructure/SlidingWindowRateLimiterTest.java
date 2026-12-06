package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for {@link SlidingWindowRateLimiter} with controlled clock. */
class SlidingWindowRateLimiterTest {

    private static final Instant START = Instant.parse("2024-01-01T00:00:00Z");
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private static final int MAX_REQUESTS = 3;

    private TestClock clock;
    private SlidingWindowRateLimiter limiter;

    private static class TestClock extends Clock {
        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private void setup() {
        clock = new TestClock(START);
        limiter = new SlidingWindowRateLimiter(MAX_REQUESTS, WINDOW, clock);
    }

    @Test
    void acquireAllowsRequestsUnderLimit() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key1");
        limiter.acquire("key1");

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void acquireBlocksAtLimit() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key1");
        limiter.acquire("key1");

        assertThatThrownBy(() -> limiter.acquire("key1"))
                .isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void acquireThrowsWithRetryAfter() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key1");
        limiter.acquire("key1");

        assertThatThrownBy(() -> limiter.acquire("key1"))
                .isInstanceOf(SourceRateLimitedException.class)
                .hasMessageContaining("Too many requests")
                .satisfies(e -> assertThat(((SourceRateLimitedException) e).getRetryAfterSeconds()).isGreaterThan(0L));
    }

    @Test
    void acquireAllowsAgainAfterWindowSlides() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key1");
        limiter.acquire("key1");

        clock.advance(WINDOW.plusSeconds(1));

        limiter.acquire("key1");

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void trackedKeysCountsMultipleKeys() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key2");
        limiter.acquire("key3");

        assertThat(limiter.trackedKeys()).isEqualTo(3);
    }

    @Test
    void evictIdleRemovesExpiredKeys() {
        setup();

        limiter.acquire("key1");
        limiter.acquire("key2");

        clock.advance(WINDOW.plusSeconds(1));
        limiter.evictIdle();

        assertThat(limiter.trackedKeys()).isZero();
    }

    @Test
    void evictIdleKeepsActiveKeys() {
        setup();

        limiter.acquire("key1");

        clock.advance(WINDOW.dividedBy(2));
        limiter.evictIdle();

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void acquireUsesOverflowBucketWhenMaxSourcesReached() {
        setup();

        for (int i = 0; i < SlidingWindowRateLimiter.MAX_SOURCES; i++) {
            limiter.acquire("key-" + i);
        }

        limiter.acquire("new-key");

        assertThat(limiter.trackedKeys()).isEqualTo(SlidingWindowRateLimiter.MAX_SOURCES + 1);
    }

    @Test
    void releaseGivesBackTheMostRecentRequestOfTheKey() {
        setup();
        for (int i = 0; i < MAX_REQUESTS; i++) {
            limiter.acquire("key1");
        }

        limiter.release("key1");

        limiter.acquire("key1");
        assertThatThrownBy(() -> limiter.acquire("key1")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void releaseOfAnUnknownKeyChangesNothing() {
        setup();

        limiter.release("never-seen");

        assertThat(limiter.trackedKeys()).isZero();
    }

    @Test
    void releaseOfAKeyBeyondTheBoundGivesBackFromTheOverflowBucket() {
        clock = new TestClock(START);
        limiter = new SlidingWindowRateLimiter(1, WINDOW, clock);
        for (int i = 0; i < SlidingWindowRateLimiter.MAX_SOURCES; i++) {
            limiter.acquire("key-" + i);
        }
        limiter.acquire("beyond-1");

        limiter.release("beyond-1");

        limiter.acquire("beyond-2");
        assertThatThrownBy(() -> limiter.acquire("beyond-3")).isInstanceOf(SourceRateLimitedException.class);
    }
}
