package ar.edu.utn.frc.tup.p4.events.kafka;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformEventOutboxBackoffTest {

    private static final Duration INITIAL = Duration.ofSeconds(5);
    private static final Duration MAX = Duration.ofMinutes(5);

    @Test
    void theWaitStartsAtTheInitialValueAndDoublesWithEachFailure() {
        assertThat(PlatformEventOutboxBackoff.delay(1, INITIAL, MAX)).isEqualTo(Duration.ofSeconds(5));
        assertThat(PlatformEventOutboxBackoff.delay(2, INITIAL, MAX)).isEqualTo(Duration.ofSeconds(10));
        assertThat(PlatformEventOutboxBackoff.delay(3, INITIAL, MAX)).isEqualTo(Duration.ofSeconds(20));
        assertThat(PlatformEventOutboxBackoff.delay(6, INITIAL, MAX)).isEqualTo(Duration.ofSeconds(160));
    }

    @Test
    void theWaitNeverPassesTheCeilingHoweverManyTimesItFailed() {
        assertThat(PlatformEventOutboxBackoff.delay(7, INITIAL, MAX)).isEqualTo(MAX);
        assertThat(PlatformEventOutboxBackoff.delay(10, INITIAL, MAX)).isEqualTo(MAX);
        assertThat(PlatformEventOutboxBackoff.delay(Integer.MAX_VALUE, INITIAL, MAX)).isEqualTo(MAX);
    }

    @Test
    void aCeilingBelowTheInitialWaitCapsTheFirstWaitToo() {
        assertThat(PlatformEventOutboxBackoff.delay(1, Duration.ofMinutes(10), MAX)).isEqualTo(MAX);
    }
}
