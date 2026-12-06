package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceRateLimiterTest {

    private static final Instant START = Instant.parse("2026-10-03T12:00:00Z");

    private final MutableClock clock = new MutableClock(START);

    private final SourceRateLimiter limiter = new SourceRateLimiter(properties(3, Duration.ofMinutes(1)), clock);

    private static AssessmentProperties properties(int max, Duration window) {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:X", 10, Duration.ofHours(1),
                new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 20,
                        Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(max, window, "X-Forwarded-For")));
    }

    private long retryAfterOf(String source) {
        try {
            limiter.acquire(source);
        } catch (SourceRateLimitedException limited) {
            return limited.getRetryAfterSeconds();
        }
        return -1;
    }

    @Test
    void allowsTheConfiguredNumberOfRequestsAndRefusesTheNext() {
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.acquire("1.2.3.4")).doesNotThrowAnyException();
        }

        assertThatThrownBy(() -> limiter.acquire("1.2.3.4")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void adviceHowLongToWaitForTheOldestRequestToLeaveTheWindow() {
        limiter.acquire("s");
        clock.advance(Duration.ofSeconds(10));
        limiter.acquire("s");
        limiter.acquire("s");

        assertThat(retryAfterOf("s")).isEqualTo(50);
        clock.advance(Duration.ofSeconds(20));
        assertThat(retryAfterOf("s")).isEqualTo(30);
    }

    @Test
    void theAdviceIsAtLeastOneSecond() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("s");
        }
        clock.advance(Duration.ofMinutes(1).minusMillis(1));

        assertThat(retryAfterOf("s")).isEqualTo(1);
    }

    @Test
    void waitingTheAdvisedTimeIsEnough() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("s");
        }
        long wait = retryAfterOf("s");
        clock.advance(Duration.ofSeconds(wait));

        assertThatCode(() -> limiter.acquire("s")).doesNotThrowAnyException();
    }

    @Test
    void aRefusedRequestDoesNotExtendTheWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("s");
        }
        clock.advance(Duration.ofSeconds(30));
        retryAfterOf("s");
        retryAfterOf("s");
        clock.advance(Duration.ofSeconds(31));

        assertThatCode(() -> limiter.acquire("s")).doesNotThrowAnyException();
    }

    @Test
    void eachSourceHasItsOwnWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("a");
        }

        assertThatCode(() -> limiter.acquire("b")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.acquire("a")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void parallelRequestsCannotSlipPastTheLimit() throws Exception {
        List<Object> outcomes = Concurrently.run(12, () -> {
            limiter.acquire("same");
            return "ok";
        });

        assertThat(outcomes).filteredOn("ok"::equals).hasSize(3);
        assertThat(outcomes).filteredOn(SourceRateLimitedException.class::isInstance).hasSize(9);
    }

    @Test
    void idleSourcesAreForgotten() {
        limiter.acquire("idle");
        limiter.acquire("busy");
        clock.advance(Duration.ofSeconds(45));
        limiter.acquire("busy");
        clock.advance(Duration.ofSeconds(30));

        limiter.evictIdleSources();

        assertThat(limiter.trackedSources()).isEqualTo(1);
    }

    @Test
    void evictionKeepsTheCountsOfTheSourcesStillInsideTheWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("s");
        }

        limiter.evictIdleSources();

        assertThatThrownBy(() -> limiter.acquire("s")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void sourcesBeyondTheBoundShareOneBucketInsteadOfGrowingTheMemory() {
        SourceRateLimiter big = new SourceRateLimiter(properties(1_000_000, Duration.ofHours(1)), clock);
        for (int i = 0; i < SourceRateLimiter.MAX_SOURCES; i++) {
            big.acquire("source-" + i);
        }

        big.acquire("one-too-many");
        big.acquire("another-one");

        assertThat(big.trackedSources()).isEqualTo(SourceRateLimiter.MAX_SOURCES + 1);
    }

    @Test
    void aReleasedRequestDoesNotSpendTheAllowanceSoOnlyFailuresAreLimited() {
        for (int i = 0; i < 10; i++) {
            limiter.acquire("203.0.113.9");
            limiter.release("203.0.113.9");
        }

        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.acquire("203.0.113.9")).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> limiter.acquire("203.0.113.9")).isInstanceOf(SourceRateLimitedException.class);
    }
}
