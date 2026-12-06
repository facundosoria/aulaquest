package ar.edu.utn.frc.tup.p4.dtos.events;

/**
 * Marker contract for an {@link EventEnvelope} payload that belongs to a
 * single order (US-138 T07, design KD15). Lets
 * {@code OutboxOrderEventPublisher} fill the outbox row's
 * {@code aggregate_id} without widening {@code OrderEventPublisher}'s
 * signature. A payload that does not implement this interface is rejected
 * with {@link IllegalArgumentException}.
 *
 * <p>The accessor is not named {@code orderId()} because a payload may
 * expose a different {@code orderId} on the wire (US-6268 T03:
 * {@code LIFE_PURCHASE_CONFIRMED} carries the external UUID, while the
 * outbox aggregate stays the internal numeric id).</p>
 */
public interface OrderScopedPayload {

    /**
     * Returns the internal, persisted order identifier this payload belongs to.
     *
     * @return the internal order identifier
     */
    Long aggregateOrderId();
}
