package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;

import java.util.Optional;
import java.util.UUID;

/**
 * Domain service managing the AI credit purchase lifecycle against LLM.
 * Single entry point for direct purchases, chests, and auctions.
 */
public interface AiCreditOrderService {

    /**
     * Reserves AI credits for an order or auction winner.
     * Persists reservation attempt and queries or retries on unknown outcome.
     *
     * @param cmd reservation command containing identifiers, quantity, and pool
     * @return persisted entity reflecting the reservation result
     */
    AiCreditOrderEntity reserve(AiCreditReservationCommand cmd);

    /**
     * Checks whether the capacity pool backing the order is deliverable.
     * Verifies that restricted_credits == 0 and pool state is not CLOSED.
     *
     * @param order the AI credit order entity
     * @return {@code true} if credits can be confirmed, {@code false} otherwise
     */
    boolean isDeliverable(AiCreditOrderEntity order);

    /**
     * Like {@link #isDeliverable(AiCreditOrderEntity)}, but tells a pool that
     * could not be read apart from one that is not deliverable.
     *
     * @param order the AI credit order entity
     * @return whether credits can be confirmed, or empty when LLM could not answer
     */
    Optional<Boolean> checkDeliverable(AiCreditOrderEntity order);

    /**
     * Marks delivery pending and requests asynchronous delivery of credits.
     * Called after the bank hold is confirmed.
     *
     * @param llmOrderId external order reference
     * @param holdId bank hold identifier confirmed in Accounting
     */
    void requestDelivery(UUID llmOrderId, String holdId);

    /**
     * Requests cancellation of a reservation when bank hold is released/expired.
     *
     * @param llmOrderId external order reference
     * @param holdId bank hold identifier, or null if never held
     */
    void requestCancellation(UUID llmOrderId, String holdId);

    /**
     * Schedules the delivery for {@link ar.edu.utn.frc.tup.p4.job.AiCreditDeliveryJob}
     * without calling LLM, so it can run inside the caller's transaction.
     *
     * <p>Also records what Accounting charged (tpi-market#375), so the
     * coins can be refunded with the exact hold {@code order_id} and debit
     * if LLM later closes the order without delivery. Nothing is scheduled
     * for a delivered order or one whose refund is requested or done.</p>
     *
     * @param llmOrderId external order reference
     * @param holdId bank hold identifier confirmed in Accounting
     * @param charge hold {@code order_id} and debited coins, or {@code null}
     *        when unknown
     */
    void scheduleDelivery(UUID llmOrderId, String holdId, AiCreditCharge charge);

    /**
     * Schedules the cancellation of a reserved order for the job without
     * calling LLM, so it can run inside the caller's transaction.
     *
     * @param llmOrderId external order reference
     * @param holdId bank hold identifier, or null if never held
     */
    void scheduleCancellation(UUID llmOrderId, String holdId);

    /**
     * Looks up an existing AI credit order by its unique LLM order identifier.
     *
     * @param llmOrderId external order reference
     * @return optional containing the entity if found
     */
    Optional<AiCreditOrderEntity> findByLlmOrderId(UUID llmOrderId);

    /**
     * Closes an undelivered AI credit order with LLM and triggers
     * a refund if configured.
     *
     * <p>Only operates on orders in {@code CLOSURE_REQUIRED} status.
     * If the order was already delivered in LLM
     * (409 {@code order_already_delivered}), it is marked as delivered
     * without refunding. If closure succeeds, evidence is stored and a
     * refund is requested. On non-retryable errors, marks the order for
     * manual reconciliation.</p>
     *
     * @param llmOrderId external order reference
     */
    void closeOrder(UUID llmOrderId);
}
