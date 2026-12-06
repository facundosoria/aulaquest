package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** One refresh per content and cooldown, and how long the caller is told to wait. */
class RepositoryRefreshGateTest {

    private static final Instant START = Instant.parse("2026-10-23T12:00:00Z");

    private static final Duration COOLDOWN = Duration.ofMinutes(1);

    private final MovableClock clock = new MovableClock();

    private final RepositoryRefreshGate gate = new RepositoryRefreshGate(COOLDOWN, clock);

    @Test
    void aSecondRefreshInsideTheCooldownIsRejectedWithTheSecondsLeft() {
        UUID contentId = UUID.randomUUID();
        gate.claim(contentId);
        clock.advance(Duration.ofMillis(20_500));

        assertThatThrownBy(() -> gate.claim(contentId))
                .isInstanceOfSatisfying(CourseException.class, rejected -> {
                    assertThat(rejected.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(rejected.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_REFRESH_TOO_SOON);
                    assertThat(rejected.getParams()).containsEntry("retry_after_seconds", 40L);
                });
    }

    @Test
    void theContentCanBeRefreshedAgainOnceTheCooldownEnds() {
        UUID contentId = UUID.randomUUID();
        gate.claim(contentId);
        clock.advance(COOLDOWN);

        assertThatCode(() -> gate.claim(contentId)).doesNotThrowAnyException();
        assertThatThrownBy(() -> gate.claim(contentId)).isInstanceOf(CourseException.class);
    }

    @Test
    void eachContentHasItsOwnCooldown() {
        gate.claim(UUID.randomUUID());

        assertThatCode(() -> gate.claim(UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void aZeroCooldownNeverRejects() {
        RepositoryRefreshGate open = new RepositoryRefreshGate(new GitHubRepositoryProperties(
                "https://api.github.test", null, null, null, null, null, Duration.ZERO));
        UUID contentId = UUID.randomUUID();
        open.claim(contentId);

        assertThatCode(() -> open.claim(contentId)).doesNotThrowAnyException();
    }

    /** A clock the test moves by hand. */
    private static final class MovableClock extends Clock {

        private Instant now = START;

        void advance(Duration step) {
            now = now.plus(step);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
