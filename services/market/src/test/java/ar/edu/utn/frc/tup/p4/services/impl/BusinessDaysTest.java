package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A business day starts at 00:00 in Buenos Aires, returned in the zone of the clock.
 */
@DisplayName("BusinessDays: 00:00 of a Buenos Aires day in the zone of the clock (Task #14342)")
class BusinessDaysTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 17);

    private static final Instant NOW = Instant.parse("2026-11-17T15:00:00Z");

    @Test
    void startOf_should_beThreeInTheMorning_withTheClockInUtc() {
        assertThat(BusinessDays.startOf(DAY, Clock.fixed(NOW, ZoneOffset.UTC)))
                .isEqualTo(LocalDateTime.parse("2026-11-17T03:00"));
    }

    @Test
    void startOf_should_beMidnight_withTheClockInBuenosAires() {
        Clock clock = Clock.fixed(NOW, ZoneId.of("America/Argentina/Buenos_Aires"));

        assertThat(BusinessDays.startOf(DAY, clock)).isEqualTo(LocalDateTime.parse("2026-11-17T00:00"));
    }
}
