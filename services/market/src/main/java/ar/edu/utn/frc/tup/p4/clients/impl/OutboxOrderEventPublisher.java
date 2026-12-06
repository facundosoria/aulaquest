package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OrderScopedPayload;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Kafka-transport {@link OrderEventPublisher} implementation (US-138 T07,
 * design KD15; order-events spec: "OrderEventPublisher port and mock
 * implementation"). Writes to {@code outbox_events} instead of calling a
 * client directly, inside the caller's active transaction; delivery
 * happens later, asynchronously, through {@code OutboxRelayJob}. Under the
 * {@code mock} transport, {@code MockOrderEventPublisher} decorates this
 * bean instead of replacing it, so the same outbox row is always written.
 */
@Component
@RequiredArgsConstructor
public class OutboxOrderEventPublisher implements OrderEventPublisher {

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * {@inheritDoc}
     *
     * @throws IllegalArgumentException when the envelope's payload does not
     *         implement {@link OrderScopedPayload}
     */
    @Override
    public void publishForOrder(String topic, UUID organizationId, EventEnvelope<?> envelope) {
        if (!(envelope.payload() instanceof OrderScopedPayload scoped)) {
            throw new IllegalArgumentException(
                    "OrderEventPublisher payload must implement OrderScopedPayload: "
                            + envelope.payload().getClass());
        }
        outboxWriter.append(topic, new SagaRouting(scoped.aggregateOrderId(), null, organizationId), envelope);
    }

    /**
     * {@inheritDoc}
     *
     * @throws NullPointerException when {@code routing} is null
     */
    @Override
    public void publish(String topic, SagaRouting routing, EventEnvelope<?> envelope) {
        outboxWriter.append(topic, Objects.requireNonNull(routing, "routing must not be null"), envelope);
    }
}
