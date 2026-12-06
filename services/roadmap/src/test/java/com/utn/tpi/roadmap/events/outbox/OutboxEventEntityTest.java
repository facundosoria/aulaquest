package com.utn.tpi.roadmap.events.outbox;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas del backoff durable, del lock de reclamo y del comportamiento terminal
 * de {@link OutboxEventEntity}.
 */
class OutboxEventEntityTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static final Duration BASE = Duration.ofSeconds(3);

    private static final Duration MAX = Duration.ofMinutes(5);

    @Test
    void firstAttemptSchedulesBetweenHalfAndFullBaseDelay() {
        OutboxEventEntity event = event(1);

        event.scheduleNextAttempt(NOW, BASE, MAX, 0.0d);
        long floorDelay = Duration.between(NOW, event.getNextAttemptAt()).toMillis();
        event.scheduleNextAttempt(NOW, BASE, MAX, 1.0d);
        long ceilDelay = Duration.between(NOW, event.getNextAttemptAt()).toMillis();

        assertThat(floorDelay).isEqualTo(BASE.toMillis() / 2);
        assertThat(ceilDelay).isEqualTo(BASE.toMillis());
    }

    @Test
    void delayGrowsExponentiallyWithAttempts() {
        OutboxEventEntity thirdAttempt = event(3);

        thirdAttempt.scheduleNextAttempt(NOW, BASE, MAX, 1.0d);

        assertThat(Duration.between(NOW, thirdAttempt.getNextAttemptAt())).isEqualTo(Duration.ofSeconds(12));
    }

    @Test
    void delayIsCappedAtMaxBackoff() {
        OutboxEventEntity manyAttempts = event(20);

        manyAttempts.scheduleNextAttempt(NOW, BASE, MAX, 1.0d);

        assertThat(Duration.between(NOW, manyAttempts.getNextAttemptAt())).isEqualTo(MAX);
    }

    @Test
    void failedEventHasNoNextAttemptAndNoLock() {
        OutboxEventEntity event = event(4);
        event.markProcessing(NOW.plusSeconds(30), "instance-a");

        event.markFailedAttempt("broker down", 5);
        event.scheduleNextAttempt(NOW, BASE, MAX);

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(event.getNextAttemptAt()).isNull();
        assertThat(event.getLockedUntil()).isNull();
        assertThat(event.getLockedBy()).isNull();
    }

    @Test
    void retryableFailureClearsTheClaimLock() {
        OutboxEventEntity event = event(1);
        event.markProcessing(NOW.plusSeconds(30), "instance-a");

        event.markFailedAttempt("timeout", 5);

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getLockedUntil()).isNull();
        assertThat(event.getLockedBy()).isNull();
    }

    @Test
    void markPublishedClearsScheduledRetryAndLock() {
        OutboxEventEntity event = event(1);
        event.scheduleNextAttempt(NOW, BASE, MAX);
        event.markProcessing(NOW.plusSeconds(30), "instance-a");

        event.markPublished("roadmap.events", NOW);

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getNextAttemptAt()).isNull();
        assertThat(event.getLockedUntil()).isNull();
        assertThat(event.getLockedBy()).isNull();
    }

    @Test
    void markProcessingSetsOwnerAndExpiration() {
        OutboxEventEntity event = event(0);

        event.markProcessing(NOW.plusSeconds(30), "instance-a");

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PROCESSING);
        assertThat(event.getLockedUntil()).isEqualTo(NOW.plusSeconds(30));
        assertThat(event.getLockedBy()).isEqualTo("instance-a");
    }

    @Test
    void lockIsExpiredOnlyWhenProcessingAndDeadlinePassed() {
        OutboxEventEntity event = event(0);
        event.markProcessing(NOW.plusSeconds(30), "instance-a");

        assertThat(event.isLockExpired(NOW.plusSeconds(29))).isFalse();
        assertThat(event.isLockExpired(NOW.plusSeconds(30))).isTrue();
        assertThat(event.isLockExpired(NOW.plusSeconds(31))).isTrue();

        event.clearLock();
        assertThat(event.getLockedUntil()).isNull();
        assertThat(event.getLockedBy()).isNull();
        assertThat(event.isLockExpired(NOW.plusSeconds(31))).isTrue();
    }

    @Test
    void aPublishedEventNeverHasAnExpiredLock() {
        OutboxEventEntity event = event(0);
        event.markPublished("roadmap.events", NOW);

        assertThat(event.isLockExpired(NOW.plusSeconds(60))).isFalse();
    }

    private OutboxEventEntity event(int attempts) {
        return OutboxEventEntity.builder()
                .eventId(UUID.randomUUID())
                .eventType(OutboxService.NODE_COMPLETED)
                .aggregateType(OutboxService.AGGREGATE_NODE)
                .aggregateId(UUID.randomUUID())
                .courseCohortId(UUID.randomUUID())
                .messageKey(UUID.randomUUID().toString())
                .payload("{\"test\":\"payload\"}")
                .status(OutboxStatus.PENDING)
                .attempts(attempts)
                .build();
    }
}
