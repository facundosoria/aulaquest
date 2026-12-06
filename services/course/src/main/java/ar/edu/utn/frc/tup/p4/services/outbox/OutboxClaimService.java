package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import ar.edu.utn.frc.tup.p4.repositories.IntegrationOutboxEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Owns the small database transactions that lease outbox rows to one relay node. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class OutboxClaimService {

    /** Highest exponent used by the retry backoff calculation. */
    private static final int MAX_BACKOFF_SHIFT = 30;

    /** Persistence of durable relay records. */
    private final IntegrationOutboxEventRepository repository;
    /** Relay timing and batch configuration. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the relay lease service.
     * @param outboxRepository persistence of durable relay records
     * @param integrationProperties relay timing and batch configuration
     */
    public OutboxClaimService(IntegrationOutboxEventRepository outboxRepository,
                              KafkaIntegrationProperties integrationProperties) {
        this.repository = outboxRepository;
        this.properties = integrationProperties;
    }

    /**
     * Leases due records using SKIP LOCKED, including records abandoned by a failed node.
     * @return records leased by this relay node
     */
    @Transactional
    public List<IntegrationOutboxEvent> claimDue() {
        Instant now = Instant.now();
        Instant lockedUntil = now.plusMillis(properties.getOutboxLockTimeoutMs());
        List<IntegrationOutboxEvent> events = repository.lockDispatchable(now,
                properties.getOutboxBatchSize());
        events.forEach(event -> {
            event.setLockToken(UUID.randomUUID());
            event.setLockedUntil(lockedUntil);
        });
        return events;
    }

    /**
     * Commits the successful broker acknowledgement while ensuring the lease still belongs to us.
     * @param event leased event acknowledged by Kafka
     */
    @Transactional
    public void published(IntegrationOutboxEvent event) {
        repository.markPublished(event.getId(), event.getLockToken(), Instant.now());
    }

    /**
     * Schedules the next exponential-backoff attempt and releases the current lease.
     * @param event leased event whose publication failed
     */
    @Transactional
    public void failed(IntegrationOutboxEvent event) {
        int shift = Math.min(event.getAttempts(), MAX_BACKOFF_SHIFT);
        long multiplier = 1L << shift;
        long baseDelay = properties.getOutboxRetryBackoffMs();
        long multiplied = baseDelay > Long.MAX_VALUE / multiplier
                ? Long.MAX_VALUE : baseDelay * multiplier;
        long delay = Math.min(properties.getOutboxRetryMaxMs(), multiplied);
        repository.reschedule(event.getId(), event.getLockToken(), Instant.now().plusMillis(delay));
    }
}
