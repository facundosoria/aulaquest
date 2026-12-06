package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DailyGoal;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Tests for per-cohort TTL, last-known-good and fail-closed behavior. */
@ExtendWith(MockitoExtension.class)
class CourseStreakSettingsProviderTest {

    private static final Duration TTL = Duration.ofMinutes(10);
    private static final UUID COHORT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_COHORT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ORGANIZATION = TestOrganizations.TEST_ORGANIZATION;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-10-29T12:00:00Z"));

    @Mock
    private CourseStreakSettingsClient client;

    @Test
    void shouldReuseSettingsWithinTtl() {
        StreakSettings configured = enabledGoal(3);
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(configured);
        CourseStreakSettingsProvider provider = provider();

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(configured);
        clock.advance(TTL.minusSeconds(1));
        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(configured);

        verify(client).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldRefreshAfterTtlExpires() {
        StreakSettings first = enabledGoal(3);
        StreakSettings second = enabledGoal(5);
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(first, second);
        CourseStreakSettingsProvider provider = provider();

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(first);
        clock.advance(TTL.plusSeconds(1));
        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(second);

        verify(client, times(2)).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldCacheEachCohortSeparately() {
        StreakSettings first = enabledGoal(3);
        StreakSettings second = enabledGoal(5);
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(first);
        when(client.fetch(OTHER_COHORT, ORGANIZATION)).thenReturn(second);
        CourseStreakSettingsProvider provider = provider();

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(first);
        assertThat(provider.settingsFor(OTHER_COHORT, ORGANIZATION)).isSameAs(second);
    }

    @Test
    void shouldServeLastKnownGoodWhenCoursesFailsAfterExpiry() {
        StreakSettings configured = enabledGoal(3);
        when(client.fetch(COHORT, ORGANIZATION))
                .thenReturn(configured)
                .thenThrow(new CourseServiceUnavailableException());
        CourseStreakSettingsProvider provider = provider();

        provider.settingsFor(COHORT, ORGANIZATION);
        clock.advance(TTL.plusSeconds(1));

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(configured);
        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(configured);
        verify(client, times(2)).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldFailClosedAndBackOffWhenThereWasNeverAGoodValue() {
        when(client.fetch(COHORT, ORGANIZATION)).thenThrow(new CourseServiceUnavailableException());
        CourseStreakSettingsProvider provider = provider();

        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        verify(client).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldRetryAfterTtlAndRecoverFromColdFailure() {
        StreakSettings configured = enabledGoal(3);
        when(client.fetch(COHORT, ORGANIZATION))
                .thenThrow(new CourseServiceUnavailableException())
                .thenReturn(configured);
        CourseStreakSettingsProvider provider = provider();

        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        clock.advance(TTL.plusSeconds(1));

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(configured);
    }

    @Test
    void shouldAskCoursesAgainAfterTheShortFailureBackoffWithoutASnapshot() {
        StreakSettings recovered = enabledGoal(3);
        when(client.fetch(COHORT, ORGANIZATION)).thenThrow(new CourseServiceUnavailableException())
                .thenReturn(recovered);
        CourseStreakSettingsProvider provider = provider();

        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        clock.advance(Duration.ofSeconds(29));
        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        clock.advance(Duration.ofSeconds(1));

        // A brief outage holds the cohort's closures for the 30 s backoff, not for the 10 min TTL.
        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(recovered);
        verify(client, times(2)).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldTreatNullClientAnswerAsAFailure() {
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(null);

        assertThatThrownBy(() -> provider().settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    void shouldStopServingLastKnownGoodAtMaximumAge() {
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(enabledGoal(3))
                .thenThrow(new CourseServiceUnavailableException());
        CourseStreakSettingsProvider provider = new CourseStreakSettingsProvider(client, TTL, clock, TTL.plusSeconds(5));
        provider.settingsFor(COHORT, ORGANIZATION);
        clock.advance(TTL);
        assertThat(provider.settingsFor(COHORT, ORGANIZATION).anyEnabled()).isTrue();
        clock.advance(Duration.ofSeconds(5));
        assertThatThrownBy(() -> provider.settingsFor(COHORT, ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
        verify(client, times(2)).fetch(COHORT, ORGANIZATION);
    }

    @Test
    void shouldRefreshFromAHealthyCoursesWhenMaximumAgeIsShorterThanTtl() {
        StreakSettings first = enabledGoal(3);
        StreakSettings second = enabledGoal(5);
        when(client.fetch(COHORT, ORGANIZATION)).thenReturn(first, second);
        CourseStreakSettingsProvider provider = new CourseStreakSettingsProvider(client, TTL, clock,
                Duration.ofMinutes(1));

        provider.settingsFor(COHORT, ORGANIZATION);
        clock.advance(Duration.ofSeconds(61));

        assertThat(provider.settingsFor(COHORT, ORGANIZATION)).isSameAs(second);
        verify(client, times(2)).fetch(COHORT, ORGANIZATION);
    }

    private CourseStreakSettingsProvider provider() {
        return new CourseStreakSettingsProvider(client, TTL, clock);
    }

    private static StreakSettings enabledGoal(int target) {
        StreakSettings base = StreakSettings.disabled();
        return new StreakSettings(base.timezone(), new DailyGoal(true, target, 10, 5),
                base.dailyStreak(), base.challengeStreak());
    }

    /** Mutable clock for deterministic TTL tests. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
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
