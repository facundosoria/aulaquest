package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bounded per-source and global attempt protection of the bootstrap exchange.
 */
class TeacherGitExchangeAttemptLimiterTest {

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Test
    void refusesASourceThatExhaustedItsWindowAndRecoversAfterIt() {
        MutableClock clock = new MutableClock(NOW);
        TeacherGitExchangeAttemptLimiter limiter = limiter(2, 100, Duration.ofMinutes(1), clock);

        limiter.acquire("10.0.0.1");
        limiter.acquire("10.0.0.1");
        assertThatThrownBy(() -> limiter.acquire("10.0.0.1"))
                .isInstanceOf(TeacherGitExchangeRateLimitedException.class);

        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        limiter.acquire("10.0.0.1");
    }

    @Test
    void limitsAttemptsGloballyEvenWhenEverySourceIsFresh() {
        MutableClock clock = new MutableClock(NOW);
        TeacherGitExchangeAttemptLimiter limiter = limiter(10, 2, Duration.ofMinutes(1), clock);

        limiter.acquire("10.0.0.1");
        limiter.acquire("10.0.0.2");
        assertThatThrownBy(() -> limiter.acquire("10.0.0.3"))
                .isInstanceOf(TeacherGitExchangeRateLimitedException.class);
    }

    @Test
    void retainsEveryAttemptUntilItsWindowExpires() {
        MutableClock clock = new MutableClock(NOW);
        TeacherGitExchangeAttemptLimiter limiter = limiter(1, 100, Duration.ofMinutes(1), clock);

        limiter.acquire("10.0.0.1");
        assertThatThrownBy(() -> limiter.acquire("10.0.0.1"))
                .isInstanceOf(TeacherGitExchangeRateLimitedException.class);
        clock.advance(Duration.ofMinutes(1));
        limiter.acquire("10.0.0.1");
    }

    private static TeacherGitExchangeAttemptLimiter limiter(int perSource, int global, Duration window, Clock clock) {
        return new TeacherGitExchangeAttemptLimiter(new TeacherGitCredentialProperties(
                Duration.ofMinutes(5), Duration.ofDays(180), "",
                new TeacherGitCredentialProperties.Exchange(perSource, global, window, "X-Forwarded-For")), clock);
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
