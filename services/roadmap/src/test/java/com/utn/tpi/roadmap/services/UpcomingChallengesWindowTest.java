package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.WindowStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regla de la ventana de los próximos desafíos: qué entra en la lista y con qué estado.
 */
class UpcomingChallengesWindowTest {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");

    private static final Instant HORIZON = NOW.plus(Duration.ofDays(30));

    private static Optional<WindowStatus> status(Instant from, Instant until) {
        return UpcomingChallengesService.statusOf(new AvailabilityWindow(from, until), NOW, HORIZON);
    }

    @Test
    @DisplayName("abre dentro del horizonte: upcoming")
    void opensWithinHorizon() {
        assertThat(status(NOW.plus(Duration.ofDays(3)), null)).contains(WindowStatus.UPCOMING);
    }

    @Test
    @DisplayName("abre justo en el horizonte: todavía entra")
    void opensAtHorizon() {
        assertThat(status(HORIZON, null)).contains(WindowStatus.UPCOMING);
    }

    @Test
    @DisplayName("abre después del horizonte: no entra")
    void opensAfterHorizon() {
        assertThat(status(HORIZON.plusSeconds(1), null)).isEmpty();
    }

    @Test
    @DisplayName("abierto con cierre futuro: open")
    void openWithClosing() {
        assertThat(status(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(2)))).contains(WindowStatus.OPEN);
        assertThat(status(null, NOW.plus(Duration.ofDays(2)))).contains(WindowStatus.OPEN);
    }

    @Test
    @DisplayName("abre exactamente ahora: from es inclusivo, cuenta como abierto")
    void opensNow() {
        assertThat(status(NOW, NOW.plus(Duration.ofDays(1)))).contains(WindowStatus.OPEN);
    }

    @Test
    @DisplayName("cerrado o cerrando ahora: until es exclusivo, no entra")
    void closed() {
        assertThat(status(null, NOW)).isEmpty();
        assertThat(status(NOW.minus(Duration.ofDays(5)), NOW.minus(Duration.ofDays(1)))).isEmpty();
    }

    @Test
    @DisplayName("ventana vacía (abre cuando ya cerró, o abre y cierra en el mismo instante): no entra")
    void emptyWindow() {
        assertThat(status(NOW.plus(Duration.ofDays(5)), NOW.plus(Duration.ofDays(3)))).isEmpty();
        assertThat(status(NOW.plus(Duration.ofDays(2)), NOW.plus(Duration.ofDays(2)))).isEmpty();
    }

    @Test
    @DisplayName("sin fechas o abierto sin cierre: no es un próximo desafío")
    void withoutDates() {
        assertThat(status(null, null)).isEmpty();
        assertThat(status(NOW.minus(Duration.ofDays(1)), null)).isEmpty();
    }
}
