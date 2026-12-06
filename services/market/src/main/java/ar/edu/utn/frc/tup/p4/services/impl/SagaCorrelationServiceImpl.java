package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Implementation of {@link SagaCorrelationService} (US-138 T07, design KD10;
 * US-9472 T04).
 */
@Service
@RequiredArgsConstructor
public class SagaCorrelationServiceImpl implements SagaCorrelationService {

    /**
     * Repository used to resolve a correlation id to its originating outbox row.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public Correlation resolve(String correlationId) {
        if (correlationId == null) {
            return null;
        }
        UUID commandEventId;
        try {
            commandEventId = UUID.fromString(correlationId);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        return outboxEventRepository.findById(commandEventId)
                .map(this::toCorrelation)
                .orElse(null);
    }

    /**
     * Maps an outbox row to its {@link Correlation}.
     *
     * @param row the resolved outbox row
     * @return the mapped correlation
     */
    private Correlation toCorrelation(OutboxEventEntity row) {
        return new Correlation(row.getAggregateType(), row.getAggregateId(), row.getEventType(),
                row.getOrganizationId());
    }
}
