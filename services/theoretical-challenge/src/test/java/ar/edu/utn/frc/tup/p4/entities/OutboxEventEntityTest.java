package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxEventEntityTest {

    @Test
    @DisplayName("INT-04 / HU32 CA7: un fallo tardio no revierte una publicacion confirmada")
    void aLateFailureCannotRevertPublished() {
        final Instant now = Instant.parse("2026-11-04T12:00:00Z");
        final OutboxEventEntity event = OutboxEventEntity.builder().status(OutboxEventEntity.STATUS_PENDING).build();
        event.markPublished(now);
        event.registerFailedAttempt(now.plusSeconds(1));
        assertThat(event.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        assertThat(event.getPublishedAt()).isEqualTo(now);
        assertThat(event.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: espera 5, 10, 20, 40, 80, 160 y luego 300 segundos sin abandonar")
    void exponentialBackoffStaysCappedWithoutGivingUp() {
        final OutboxEventEntity event = OutboxEventEntity.builder().status(OutboxEventEntity.STATUS_PENDING).build();
        Instant now = Instant.parse("2026-10-23T12:00:00Z");
        final long[] delays = {5, 10, 20, 40, 80, 160, 300, 300, 300, 300, 300, 300};
        for (final long delay : delays) {
            event.registerFailedAttempt(now);
            assertThat(event.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
            assertThat(event.getNextAttemptAt()).isEqualTo(now.plusSeconds(delay));
            assertThat(event.getPublishedAt()).isNull();
            now = event.getNextAttemptAt();
        }
        assertThat(event.getAttempts()).isEqualTo(delays.length);
    }

    @Test
    @DisplayName("HU54 T4: el fallo 62 sigue esperando cinco minutos, sin desbordar ni abandonar la fila")
    void sixtySecondFailureKeepsTheMaximumBackoff() {
        final Instant now = Instant.parse("2026-10-23T12:00:00Z");
        final OutboxEventEntity event = OutboxEventEntity.builder().attempts(61).build();

        event.registerFailedAttempt(now);

        assertThat(event.getAttempts()).isEqualTo(62);
        assertThat(event.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(event.getNextAttemptAt()).isEqualTo(now.plusSeconds(300));
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: un contador saturado conserva backoff y permite publicar")
    void saturatedCounterDoesNotBreakRetriesOrPublication() {
        final Instant now = Instant.parse("2026-10-23T12:00:00Z");
        final OutboxEventEntity event = OutboxEventEntity.builder().attempts(Integer.MAX_VALUE).build();

        event.registerFailedAttempt(now);

        assertThat(event.getAttempts()).isEqualTo(Integer.MAX_VALUE);
        assertThat(event.getNextAttemptAt()).isEqualTo(now.plusSeconds(300));
        event.markPublished(now.plusSeconds(300));
        assertThat(event.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        assertThat(event.getAttempts()).isEqualTo(Integer.MAX_VALUE);
    }
}
