package ar.edu.utn.frc.tup.p4.dtos.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A stored timestamp is read in the zone of the clock: the same moment
 * stored by a server in UTC or in Argentine time is the same instant.
 */
@DisplayName("WireTimestamps: stored timestamps as instants (Task #14349)")
class WireTimestampsTest {

    private static final Instant NOW = Instant.parse("2026-11-20T15:00:00Z");
    private static final Instant LATE_ON_17_ART = Instant.parse("2026-11-18T01:00:00Z");

    @Test
    void of_should_readTheStoredValueInUtc_when_theClockIsInUtc() {
        Clock utc = Clock.fixed(NOW, ZoneOffset.UTC);

        assertThat(WireTimestamps.of(LocalDateTime.of(2026, 11, 18, 1, 0), utc)).isEqualTo(LATE_ON_17_ART);
    }

    @Test
    void of_should_readTheStoredValueInArgentineTime_when_theClockIsInArgentina() {
        Clock art = Clock.fixed(NOW, ZoneId.of("America/Argentina/Buenos_Aires"));

        assertThat(WireTimestamps.of(LocalDateTime.of(2026, 11, 17, 22, 0), art)).isEqualTo(LATE_ON_17_ART);
    }

    @Test
    void of_should_keepNull() {
        assertThat(WireTimestamps.of(null, Clock.fixed(NOW, ZoneOffset.UTC))).isNull();
    }
}
