package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Implementation of {@link ProcessedEventService} (US-138 T07, design KD7).
 */
@Service
public class ProcessedEventServiceImpl implements ProcessedEventService {

    /**
     * Repository for the idempotent-consumption dedupe table.
     */
    private final ProcessedEventRepository processedEventRepository;

    /**
     * Builds the service with its repository collaborator.
     *
     * @param repository repository for the dedupe table
     */
    public ProcessedEventServiceImpl(ProcessedEventRepository repository) {
        this.processedEventRepository = repository;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean markProcessed(UUID organizationId, String consumer, UUID eventId, String eventType) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("ProcessedEventService.markProcessed requires an active transaction");
        }
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(consumer, "consumer must not be null");
        if (processedEventRepository.existsById(new ProcessedEventEntity.Key(organizationId, consumer, eventId))) {
            return false;
        }
        processedEventRepository.saveAndFlush(ProcessedEventEntity.builder()
                .organizationId(organizationId)
                .consumer(consumer)
                .eventId(eventId)
                .eventType(eventType)
                .processedAt(Instant.now())
                .build());
        return true;
    }
}
