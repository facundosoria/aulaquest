package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CatalogEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.UUID;

/**
 * Kafka-transport {@link CatalogEventPublisher} implementation (US-1052 T02).
 * Writes to {@code outbox_events} inside the caller's active transaction,
 * as an {@code "OFFER"} row with the caller's message key; delivery happens
 * later through {@code OutboxRelayJob}. Under the {@code mock} transport,
 * {@code MockCatalogEventPublisher} decorates this bean, so the same outbox
 * row is always written.
 */
@Component
@RequiredArgsConstructor
public class OutboxCatalogEventPublisher implements CatalogEventPublisher {

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * {@inheritDoc}
     */
    @Override
    public void publish(String topic, UUID organizationId, Long offerId, String messageKey,
                        EventEnvelope<?> envelope) {
        outboxWriter.append(topic,
                new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, offerId, messageKey, organizationId), envelope);
    }
}
