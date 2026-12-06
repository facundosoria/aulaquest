package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExpirationResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Strict expiration union of the issuance contract: elapsed DAYS presets, a
 * local calendar DATE resolved to the start of the next day in its IANA zone,
 * and NEVER without any sentinel deadline.
 */
class TeacherGitCredentialExpirationTest {

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    private static final Duration DEFAULT_TTL = Duration.ofDays(180);

    @Test
    void everyPresetCountsFromTheExchangeWithTheServerClock() {
        for (int days : new int[] {7, 15, 30, 90, 180}) {
            TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("DAYS", days, null, null,
                    NOW);
            assertThat(selection.mode()).isEqualTo(TeacherGitExpirationMode.DURATION);
            assertThat(selection.ttlSeconds()).isEqualTo(Duration.ofDays(days).toSeconds());
            assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(NOW.plusSeconds(days * 86400L));
        }
    }

    @Test
    void aNonPresetDurationIsRejected() {
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DAYS", 10, null, null, NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DAYS", null, null, null, NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
    }

    @Test
    void aLocalDateIncludesTheWholeDayInANonUtcZone() {
        TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("DATE", null, "2026-12-20",
                "America/Argentina/Buenos_Aires", NOW);

        assertThat(selection.mode()).isEqualTo(TeacherGitExpirationMode.DATE);
        assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(Instant.parse("2026-12-21T03:00:00Z"));
    }

    @Test
    void aLocalDateUsesZoneRulesAcrossADstTransition() {
        TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("DATE", null, "2026-03-08",
                "America/New_York", Instant.parse("2026-03-01T00:00:00Z"));

        assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(Instant.parse("2026-03-09T04:00:00Z"));
    }

    @Test
    void utcIsAcceptedAndResolvesToTheNextUtcMidnight() {
        TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("DATE", null, "2026-12-20",
                "UTC", NOW);

        assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(Instant.parse("2026-12-21T00:00:00Z"));
    }

    @Test
    void aSkippedMidnightUsesTheFirstValidInstantOfTheNextDay() {
        TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("DATE", null, "2026-09-05",
                "America/Santiago", Instant.parse("2026-09-01T00:00:00Z"));

        assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(Instant.parse("2026-09-06T04:00:00Z"));
    }

    @Test
    void aDateInsideThePostgresRangeIsNotCappedArbitrarily() {
        TeacherGitExpirationSelection lastYearOfTheRange = TeacherGitExpirationResolver.resolve("DATE", null,
                "+294276-12-30", "UTC", NOW);

        assertThat(lastYearOfTheRange.resolveDeadline(NOW, DEFAULT_TTL))
                .isEqualTo(Instant.parse("+294276-12-31T00:00:00Z"));
    }

    @Test
    void aDateResolvingPastThePostgresRangeIsRejected() {
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "+294276-12-31", "UTC", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "+999999999-12-31", "UTC", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
    }

    @Test
    void neverCarriesNoDeadlineAndNoSentinel() {
        TeacherGitExpirationSelection selection = TeacherGitExpirationResolver.resolve("NEVER", null, null, null, NOW);

        assertThat(selection.mode()).isEqualTo(TeacherGitExpirationMode.NEVER);
        assertThat(selection.ttlSeconds()).isNull();
        assertThat(selection.absoluteDeadline()).isNull();
        assertThat(selection.resolveDeadline(NOW, DEFAULT_TTL)).isNull();
    }

    @Test
    void aPastOrInvalidDateIsRejectedAtCreation() {
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "2026-10-31",
                "America/Argentina/Buenos_Aires", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "2026-13-40",
                "America/Argentina/Buenos_Aires", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "2026-12-20",
                "Not/AZone", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
    }

    @Test
    void anOffsetOrGmtAliasZoneIdIsRejected() {
        for (String zone : new String[] {"+03:00", "-05:00", "Z", "GMT", "GMT0", "Etc/GMT+3", "Etc/UTC",
                "Universal", "Zulu", "UCT"}) {
            assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", null, "2026-12-20", zone, NOW))
                    .as(zone)
                    .isInstanceOf(TeacherGitProfileValidationException.class);
        }
    }

    @Test
    void membersOfAnotherVariantAreRejected() {
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("NEVER", 7, null, null, NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DAYS", 7, null,
                "America/Argentina/Buenos_Aires", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("NEVER", null, "2026-12-20", null, NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("DATE", 7, "2026-12-20",
                "America/Argentina/Buenos_Aires", NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> TeacherGitExpirationResolver.resolve("UNKNOWN", null, null, null, NOW))
                .isInstanceOf(TeacherGitProfileValidationException.class);
    }

    @Test
    void anOmittedSelectionUsesTheConfiguredLegacyDurationAtExchange() {
        TeacherGitExpirationSelection legacy = TeacherGitExpirationSelection.legacyDuration();

        assertThat(legacy.mode()).isEqualTo(TeacherGitExpirationMode.DURATION);
        assertThat(legacy.ttlSeconds()).isNull();
        assertThat(legacy.resolveDeadline(NOW, DEFAULT_TTL)).isEqualTo(NOW.plus(DEFAULT_TTL));
    }
}
