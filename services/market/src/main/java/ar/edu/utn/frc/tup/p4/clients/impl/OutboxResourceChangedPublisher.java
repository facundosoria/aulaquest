package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Kafka-transport {@link ResourceChangedPublisher} (tpi-market#445). Builds
 * the {@code RESOURCE_CHANGED} envelope and writes it to {@code outbox_events}
 * as a {@code RESOURCE_CHANGED} row on {@code market.events}, keyed by course
 * id; {@code OutboxRelayJob} delivers it after commit.
 *
 * <p>The signals already written are remembered in a synchronization of the
 * current transaction. Spring suspends the synchronizations of a caller
 * during a {@code REQUIRES_NEW}, so each physical transaction dedups on its
 * own. Under the {@code mock} transport {@code MockResourceChangedPublisher}
 * decorates this bean.</p>
 */
@Component
@RequiredArgsConstructor
public class OutboxResourceChangedPublisher implements ResourceChangedPublisher {

    /** Shared writer serializing and persisting the outbox row. */
    private final OutboxWriter outboxWriter;

    /** Producer name and {@code market.events} topic. */
    private final MessagingProperties messagingProperties;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<UUID> publish(UUID organizationId, String courseId, Long aggregateId,
                                  ResourceChangedPayloadDto payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("ResourceChangedPublisher.publish requires an active transaction");
        }
        if (!firstInTransaction(new SignalKey(organizationId, payload))) {
            return Optional.empty();
        }
        EventEnvelope<ResourceChangedPayloadDto> envelope = EventEnvelope.of(
                ResourceChangedPayloadDto.EVENT_TYPE, messagingProperties.getProducer(), payload);
        return Optional.of(outboxWriter.append(messagingProperties.getTopics().getMarketEvents(),
                new OutboxRouting(OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED, aggregateId, courseId,
                        organizationId), envelope));
    }

    /**
     * Records the signal in the current transaction.
     *
     * @param key organization and payload of the signal
     * @return {@code false} when the transaction already recorded it; always
     *     {@code true} without synchronization, since nothing can be shared
     */
    private static boolean firstInTransaction(SignalKey key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return true;
        }
        SignalsOfTransaction signals = TransactionSynchronizationManager.getSynchronizations().stream()
                .filter(SignalsOfTransaction.class::isInstance)
                .map(SignalsOfTransaction.class::cast)
                .findFirst()
                .orElseGet(() -> {
                    SignalsOfTransaction created = new SignalsOfTransaction();
                    TransactionSynchronizationManager.registerSynchronization(created);
                    return created;
                });
        return signals.keys.add(key);
    }

    /**
     * Identity of a signal within one transaction.
     *
     * @param organizationId organization of the row
     * @param payload resource, scope and audience
     */
    private record SignalKey(UUID organizationId, ResourceChangedPayloadDto payload) {
    }

    /**
     * Signals written by one physical transaction; dropped with its
     * synchronizations when the transaction completes.
     */
    private static final class SignalsOfTransaction implements TransactionSynchronization {

        /** Signals already written. */
        private final Set<SignalKey> keys = new HashSet<>();
    }
}
