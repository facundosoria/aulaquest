package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.GoalEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.UUID;

/**
 * Kafka-transport {@link GoalEventPublisher} implementation
 * (US-9479 T02 / Task-9560). Writes to {@code outbox_events} inside the
 * caller's active transaction, as a {@code "GOAL"} row with the caller's
 * message key (course id); delivery happens later through
 * {@code OutboxRelayJob}. Under the {@code mock} transport,
 * {@code MockGoalEventPublisher} decorates this bean, so the same outbox
 * row is always written.
 */
@Component
@RequiredArgsConstructor
public class OutboxGoalEventPublisher implements GoalEventPublisher {

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * {@inheritDoc}
     */
    @Override
    public void publish(String topic, UUID organizationId, Long goalId, String messageKey,
                        EventEnvelope<?> envelope) {
        outboxWriter.append(topic,
                new OutboxRouting(OutboxEventEntity.AGGREGATE_GOAL, goalId, messageKey, organizationId), envelope);
    }
}
