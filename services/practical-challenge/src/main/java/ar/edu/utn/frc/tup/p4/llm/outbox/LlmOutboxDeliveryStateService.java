package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Applies outbox delivery transitions in independent database transactions. */
@Service
@RequiredArgsConstructor
public class LlmOutboxDeliveryStateService {

    /** Prevents overflow while calculating powers of two for the backoff. */
    private static final int MAX_BACKOFF_EXPONENT = 30;

    /** Durable outbox access. */
    private final LlmOutboxRepository repository;
    /** Retry limits and backoff. */
    private final LlmKafkaProperties properties;

    /**
     * Marks a row as acknowledged by Kafka.
     * @param eventId outbox event identifier
     */
    @Transactional
    public void markPublished(UUID eventId) {
        repository.findByIdForUpdate(eventId).ifPresent(event -> {
            event.markPublished();
            repository.save(event);
        });
    }

    /**
     * Defers or parks a row after a broker failure.
     * @param eventId outbox event identifier
     * @param failure broker failure
     */
    @Transactional
    public void markFailed(UUID eventId, Throwable failure) {
        repository.findByIdForUpdate(eventId).ifPresent(event -> {
            if (event.getStatus() != LlmOutboxStatus.PENDING) {
                return;
            }
            int failedAttempt = event.getAttempts() + 1;
            event.markFailedAttempt(Instant.now(), retryDelay(failedAttempt),
                    properties.outboxMaxAttempts(), failureSummary(failure));
            repository.save(event);
        });
    }

    private Duration retryDelay(int failedAttempt) {
        long initialMillis = properties.outboxInitialBackoff().toMillis();
        long maxMillis = properties.outboxMaxBackoff().toMillis();
        long multiplier = 1L << Math.min(failedAttempt - 1, MAX_BACKOFF_EXPONENT);
        long candidate = initialMillis > maxMillis / multiplier
                ? maxMillis : initialMillis * multiplier;
        return Duration.ofMillis(Math.min(candidate, maxMillis));
    }

    private String failureSummary(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
