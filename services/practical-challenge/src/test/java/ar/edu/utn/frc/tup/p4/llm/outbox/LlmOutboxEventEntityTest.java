package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests for {@link LlmOutboxEventEntity} domain logic. */
class LlmOutboxEventEntityTest {

    private static final Instant NOW = Instant.parse("2024-01-01T00:00:00Z");
    private static final int MAX_ATTEMPTS = 3;

    private LlmOutboxEventEntity newEvent() {
        return LlmOutboxEventEntity.builder()
                .id(UUID.randomUUID())
                .aggregateId("attempt-1")
                .organizationId(UUID.randomUUID())
                .eventType("ATTEMPT_STARTED")
                .eventBody("{}")
                .traceparent("00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01")
                .requestId("req-1")
                .status(LlmOutboxStatus.PENDING)
                .attempts(0)
                .createdAt(NOW)
                .build();
    }

    @Test
    void retainSetsHeldStatusWithErrorAndReviewTime() {
        var event = newEvent();
        var reviewAt = NOW.plus(Duration.ofHours(1));

        event.retain("policy-hold", reviewAt);

        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(event.getLastError()).isEqualTo("policy-hold");
        assertThat(event.getNextAttemptAt()).isEqualTo(reviewAt);
    }

    @Test
    void releaseSetsPendingStatus() {
        var event = newEvent();
        event.retain("hold", NOW.plusSeconds(60));

        event.release();

        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
    }

    @Test
    void markPublishedSetsPublishedStatusAndTimestamp() {
        var event = newEvent();

        event.markPublished();

        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();
    }

    @Test
    void markFailedAttemptIncrementsAttemptsAndSetsNextRetry() {
        var event = newEvent();
        var retryDelay = Duration.ofSeconds(30);

        event.markFailedAttempt(NOW, retryDelay, MAX_ATTEMPTS, "timeout");

        assertThat(event.getAttempts()).isEqualTo(1);
        assertThat(event.getNextAttemptAt()).isEqualTo(NOW.plus(retryDelay));
        assertThat(event.getLastError()).isEqualTo("timeout");
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
    }

    @Test
    void markFailedAttemptMarksFailedWhenMaxAttemptsReached() {
        var event = newEvent();
        event.markFailedAttempt(NOW, Duration.ofSeconds(30), MAX_ATTEMPTS, "err1");
        event.markFailedAttempt(NOW, Duration.ofSeconds(30), MAX_ATTEMPTS, "err2");

        event.markFailedAttempt(NOW, Duration.ofSeconds(30), MAX_ATTEMPTS, "err3");

        assertThat(event.getAttempts()).isEqualTo(3);
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.FAILED);
    }

    @Test
    void markFailedAttemptTruncatesLongError() {
        var event = newEvent();
        var longError = "x".repeat(1500);

        event.markFailedAttempt(NOW, Duration.ofSeconds(30), MAX_ATTEMPTS, longError);

        assertThat(event.getLastError()).hasSize(1000);
    }

    @Test
    void markFailedAttemptAcceptsNullError() {
        var event = newEvent();

        event.markFailedAttempt(NOW, Duration.ofSeconds(30), MAX_ATTEMPTS, null);

        assertThat(event.getLastError()).isNull();
        assertThat(event.getAttempts()).isEqualTo(1);
    }
}
