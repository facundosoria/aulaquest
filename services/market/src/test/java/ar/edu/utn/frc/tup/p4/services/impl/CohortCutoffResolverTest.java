package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CohortCutoffResolver}: the inclusive cohort end date
 * cut at 00:00 of the next day in Buenos Aires, expressed in the zone of the
 * application clock (Task #9331 B2).
 */
class CohortCutoffResolverTest {

    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");

    private static final Instant NOW = Instant.parse("2026-10-16T13:00:00Z");

    private final CourseCohortClient client = mock(CourseCohortClient.class);

    private CohortCutoffResolver resolverIn(ZoneId zone) {
        return new CohortCutoffResolver(client, Clock.fixed(NOW, zone));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "UTC, 2026-12-01T03:00",
        "America/Argentina/Buenos_Aires, 2026-12-01T00:00",
        "Europe/Madrid, 2026-12-01T04:00",
        "Asia/Tokyo, 2026-12-01T12:00"
    })
    @DisplayName("end_date 2026-11-30 cuts at 2026-12-01T00:00 Buenos Aires (03:00Z), in the clock's zone")
    void currentCutoff_should_cutAtNextMidnightInBuenosAires(String zone, String expected) {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        ZoneId clockZone = ZoneId.of(zone);

        LocalDateTime cutoff = resolverIn(clockZone).currentCutoff("C1");

        assertThat(cutoff).isEqualTo(LocalDateTime.parse(expected));
        assertThat(cutoff.atZone(clockZone).toInstant()).isEqualTo(Instant.parse("2026-12-01T03:00:00Z"));
    }

    @Test
    @DisplayName("the end date is inclusive: 23:59 Buenos Aires of that day is the last available minute")
    void currentCutoff_should_leaveLastMinuteOfEndDate() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        LocalDateTime lastMinute = LocalDateTime.of(2026, 11, 30, 23, 59);

        LocalDateTime cutoff = resolverIn(BUENOS_AIRES).currentCutoff("C1");

        assertThat(lastMinute).isBefore(cutoff);
        assertThat(Duration.between(lastMinute, cutoff)).isEqualTo(Duration.ofMinutes(1));
        assertThat(LocalDateTime.of(2026, 12, 1, 0, 0)).isEqualTo(cutoff);
    }

    @Test
    @DisplayName("no active cohort (404 or not active) means the market is disabled: no sales")
    void currentCutoff_should_disableMarket_when_cohortNotAvailable() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolverIn(BUENOS_AIRES).currentCutoff("C1"))
                .isInstanceOf(CourseMarketDisabledException.class)
                .extracting("courseId").isEqualTo("C1");
    }

    @Test
    @DisplayName("an unavailable Cursos propagates unchanged: fail closed, never unlimited")
    void currentCutoff_should_propagate_when_cursosUnavailable() {
        CourseServiceUnavailableException unavailable = new CourseServiceUnavailableException();
        when(client.findCohortEndDate("C1")).thenThrow(unavailable);

        assertThatThrownBy(() -> resolverIn(BUENOS_AIRES).currentCutoff("C1")).isSameAs(unavailable);
    }

    @Test
    @DisplayName("repeated calls within TTL return cached cutoff without re-querying Cursos")
    void currentCutoff_should_cacheResultAcrossMultipleCallsWithinTtl() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        CohortCutoffResolver resolver = resolverIn(BUENOS_AIRES);

        LocalDateTime first = resolver.currentCutoff("C1");
        LocalDateTime second = resolver.currentCutoff("C1");

        assertThat(first).isEqualTo(second);
        verify(client, times(1)).findCohortEndDate("C1");
    }

    @Test
    @DisplayName("the cache is per organization: one organization's entry never answers another")
    void currentCutoff_should_notShareCacheAcrossOrganizations() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        CohortCutoffResolver resolver = resolverIn(BUENOS_AIRES);

        CourseCallOrganization.runAs(UUID.randomUUID(), () -> resolver.currentCutoff("C1"));
        CourseCallOrganization.runAs(UUID.randomUUID(), () -> resolver.currentCutoff("C1"));

        verify(client, times(2)).findCohortEndDate("C1");
    }

    @Test
    @DisplayName("a zero TTL disables the cache: every call asks Cursos, even with a clock that goes back")
    void currentCutoff_should_askCursosEveryTime_when_ttlIsZero() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        Clock clock = mock(Clock.class);
        when(clock.getZone()).thenReturn(BUENOS_AIRES);
        when(clock.instant()).thenReturn(NOW.plusSeconds(10), NOW);
        CohortCutoffResolver resolver = new CohortCutoffResolver(client, clock, 0);

        resolver.currentCutoff("C1");
        resolver.currentCutoff("C1");

        verify(client, times(2)).findCohortEndDate("C1");
    }

    @Test
    @DisplayName("an entry older than the TTL is refreshed from Cursos")
    void currentCutoff_should_requeryCursosAfterTtl() {
        when(client.findCohortEndDate("C1")).thenReturn(Optional.of(LocalDate.of(2026, 11, 30)));
        Clock clock = mock(Clock.class);
        when(clock.getZone()).thenReturn(BUENOS_AIRES);
        when(clock.instant()).thenReturn(NOW, NOW.plusSeconds(59), NOW.plusSeconds(61));
        CohortCutoffResolver resolver = new CohortCutoffResolver(client, clock);

        resolver.currentCutoff("C1");
        resolver.currentCutoff("C1");
        verify(client, times(1)).findCohortEndDate("C1");

        resolver.currentCutoff("C1");
        verify(client, times(2)).findCohortEndDate("C1");
    }
}
