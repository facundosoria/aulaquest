package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ING-008: the batch route is limited per session and a normal cadence is never refused. */
class IngestionRateLimiterTest {

    private static final Instant START = Instant.parse("2026-10-03T12:00:00Z");

    private final MutableClock clock = new MutableClock(START);

    private final IngestionRateLimiter limiter = new IngestionRateLimiter(
            new AssessmentIngestionProperties(1_048_576L, 500, 262_144L,
                    new AssessmentIngestionProperties.RateLimit(3, Duration.ofMinutes(1))), clock);

    private long retryAfterOf(String sessionId) {
        try {
            limiter.acquire(sessionId);
        } catch (SourceRateLimitedException limited) {
            return limited.getRetryAfterSeconds();
        }
        return -1;
    }

    @Test
    void allowsTheConfiguredNumberOfBatchesAndRefusesTheNext() {
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.acquire("session-1")).doesNotThrowAnyException();
        }

        assertThatThrownBy(() -> limiter.acquire("session-1")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void eachSessionHasItsOwnWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("session-1");
        }

        assertThatCode(() -> limiter.acquire("session-2")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.acquire("session-1")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void advisesHowLongToWaitAndWaitingIsEnough() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("session-1");
        }
        long wait = retryAfterOf("session-1");
        assertThat(wait).isEqualTo(60);

        clock.advance(Duration.ofSeconds(wait));
        assertThatCode(() -> limiter.acquire("session-1")).doesNotThrowAnyException();
    }

    @Test
    void aRefusedBatchDoesNotExtendTheWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("session-1");
        }
        clock.advance(Duration.ofSeconds(30));
        retryAfterOf("session-1");
        retryAfterOf("session-1");
        clock.advance(Duration.ofSeconds(31));

        assertThatCode(() -> limiter.acquire("session-1")).doesNotThrowAnyException();
    }

    @Test
    void idleSessionsAreForgotten() {
        limiter.acquire("idle");
        limiter.acquire("busy");
        clock.advance(Duration.ofSeconds(61));
        limiter.acquire("busy");

        limiter.evictIdleSessions();

        assertThat(limiter.trackedSessions()).isEqualTo(1);
    }
}
