package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;

import java.util.function.Function;

/**
 * Runs a purchase at most once per idempotency key: a new key creates the
 * order, a retry with matching content replays the original response, and
 * a reused key with different content or a different owner is a conflict.
 */
public interface PurchaseIdempotencyService {

    /**
     * Runs the purchase at most once per idempotency key.
     *
     * @param ctx key, student, course and offer of the request
     * @param firstExecution creates the order and maps its response;
     *     receives the computed fingerprint, which it MUST persist on the
     *     order
     * @param replay builds the response from an already-persisted order
     * @param <T> the mapped response type
     * @return the response, from either the new order or the replayed one
     * @throws ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException
     *     when the key was used by another student or for different
     *     purchase content
     */
    <T> T executeOnce(PurchaseIdempotencyContext ctx, Function<String, T> firstExecution, Function<OrderEntity, T> replay);
}
