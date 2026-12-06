package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LaunchScriptRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-10-17T12:00:00Z"));

    private LaunchScriptRateLimiter limiter(int max) {
        return new LaunchScriptRateLimiter(
                new LaunchScriptProperties(new LaunchScriptProperties.RateLimit(max, Duration.ofMinutes(1))), clock);
    }

    @Test
    void refusesASourceOverItsBudgetAndLetsItInOnceTheWindowPasses() {
        LaunchScriptRateLimiter limiter = limiter(2);
        limiter.acquire("203.0.113.1");
        limiter.acquire("203.0.113.1");

        assertThatThrownBy(() -> limiter.acquire("203.0.113.1"))
                .isInstanceOfSatisfying(SourceRateLimitedException.class,
                        limited -> assertThat(limited.getRetryAfterSeconds()).isEqualTo(60));

        clock.advance(Duration.ofMinutes(1));
        assertThatCode(() -> limiter.acquire("203.0.113.1")).doesNotThrowAnyException();
    }

    @Test
    void countsEachSourceApart() {
        LaunchScriptRateLimiter limiter = limiter(1);
        limiter.acquire("203.0.113.1");

        assertThatCode(() -> limiter.acquire("203.0.113.2")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.acquire("203.0.113.1")).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void forgetsIdleSources() {
        LaunchScriptRateLimiter limiter = limiter(1);
        limiter.acquire("203.0.113.1");
        clock.advance(Duration.ofMinutes(2));

        limiter.evictIdleSources();

        assertThatCode(() -> limiter.acquire("203.0.113.1")).doesNotThrowAnyException();
    }

    @Test
    void refusesAnInvalidSettingNamingIt() {
        assertThatThrownBy(() -> new LaunchScriptProperties.RateLimit(0, Duration.ofMinutes(1)))
                .hasMessageContaining("app.assessment.launch-script.rate-limit.max-requests");
        assertThatThrownBy(() -> new LaunchScriptProperties.RateLimit(1, Duration.ZERO))
                .hasMessageContaining("app.assessment.launch-script.rate-limit.window");
        assertThatThrownBy(() -> new LaunchScriptProperties.RateLimit(1, null))
                .hasMessageContaining("app.assessment.launch-script.rate-limit.window");
    }
}
