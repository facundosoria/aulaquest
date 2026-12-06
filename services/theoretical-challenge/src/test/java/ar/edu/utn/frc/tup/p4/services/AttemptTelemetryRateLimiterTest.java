package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU113 CA2: límite de 30 lotes por minuto por intento, sin acumular intentos viejos en memoria. */
class AttemptTelemetryRateLimiterTest {

    private static final Instant START = Instant.parse("2026-10-21T12:00:00Z");

    /** Lotes por minuto que admite HU113 por intento. */
    private static final int LIMIT = 30;

    /** Intentos que mandan un lote cada uno, para ver que el mapa se vacía. */
    private static final int ATTEMPTS = 50;

    @Test
    @DisplayName("HU113 CA2: el lote 31 dentro del minuto responde 429 con Retry-After")
    void theThirtyFirstBatchInAMinuteIsRejected() {
        final MovableClock clock = new MovableClock(START);
        final AttemptTelemetryRateLimiter limiter = new AttemptTelemetryRateLimiter(clock);
        final UUID attempt = UUID.randomUUID();
        for (int i = 0; i < LIMIT; i++) {
            limiter.acquire(attempt);
        }

        assertThatThrownBy(() -> limiter.acquire(attempt))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(error.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
                });

        clock.advance(Duration.ofSeconds(61));
        limiter.acquire(attempt);
    }

    @Test
    @DisplayName("HU113 CA2: las ventanas de los intentos que dejaron de mandar lotes se liberan")
    void idleAttemptsAreReleased() {
        final MovableClock clock = new MovableClock(START);
        final AttemptTelemetryRateLimiter limiter = new AttemptTelemetryRateLimiter(clock);
        for (int i = 0; i < ATTEMPTS; i++) {
            limiter.acquire(UUID.randomUUID());
        }
        assertThat(limiter.trackedAttempts()).isEqualTo(ATTEMPTS);

        clock.advance(Duration.ofSeconds(61));
        limiter.acquire(UUID.randomUUID());

        assertThat(limiter.trackedAttempts()).as("solo queda el intento que acaba de mandar").isEqualTo(1);
    }

    /** Reloj que la prueba adelanta a mano. */
    private static final class MovableClock extends Clock {
        /** Instante actual del reloj. */
        private Instant now;

        private MovableClock(final Instant start) {
            this.now = start;
        }

        private void advance(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
