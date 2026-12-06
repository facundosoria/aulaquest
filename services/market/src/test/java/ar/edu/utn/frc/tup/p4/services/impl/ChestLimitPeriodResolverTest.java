package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestLimitPeriodResolver: start of DAY, WEEK and COHORT in Buenos Aires (US-12003 T02)")
class ChestLimitPeriodResolverTest {

    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");

    @Test
    void day_should_startAtMidnightInBuenosAires_withTheJvmInUtc() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-23T02:30:00Z", ZoneOffset.UTC);

        assertThat(resolver.periodStart(ChestLimitPeriod.DAY)).isEqualTo(LocalDateTime.parse("2026-10-22T03:00"));
    }

    @Test
    void day_should_startAtMidnight_withTheClockInBuenosAires() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-23T18:00:00Z", BUENOS_AIRES);

        assertThat(resolver.periodStart(ChestLimitPeriod.DAY)).isEqualTo(LocalDateTime.parse("2026-10-23T00:00"));
    }

    @Test
    void sundayNight_should_belongToTheWeekThatStartedOnMonday() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-26T02:00:00Z", ZoneOffset.UTC);

        assertThat(resolver.periodStart(ChestLimitPeriod.WEEK)).isEqualTo(LocalDateTime.parse("2026-10-19T03:00"));
    }

    @Test
    void mondayAtMidnight_should_openANewWeek() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-26T03:00:00Z", ZoneOffset.UTC);

        assertThat(resolver.periodStart(ChestLimitPeriod.WEEK)).isEqualTo(LocalDateTime.parse("2026-10-26T03:00"));
    }

    @Test
    void week_should_startOnMonday_withTheClockInBuenosAires() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-23T18:00:00Z", BUENOS_AIRES);

        assertThat(resolver.periodStart(ChestLimitPeriod.WEEK)).isEqualTo(LocalDateTime.parse("2026-10-19T00:00"));
    }

    @Test
    void cohort_should_haveNoLowerBound() {
        ChestLimitPeriodResolver resolver = resolverAt("2026-10-23T18:00:00Z", ZoneOffset.UTC);

        assertThat(resolver.periodStart(ChestLimitPeriod.COHORT)).isNull();
    }

    private static ChestLimitPeriodResolver resolverAt(String instant, ZoneId zone) {
        return new ChestLimitPeriodResolver(Clock.fixed(Instant.parse(instant), zone));
    }
}
