package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;

/**
 * Writes the purchase outcome notices of US-1051 to the outbox (T02,
 * purchase notice contract version 1).
 *
 * <p>Both methods must run inside the transaction that took the order to
 * its final state, so a rollback leaves no notice, and Kafka being down
 * never blocks closing the purchase: the relay retries the row later with
 * the same {@code eventId}. The row is keyed by the order's student.</p>
 */
public interface PurchaseNoticeService {

    /**
     * Writes {@code PURCHASE_CONFIRMED} for an order that just became
     * {@code CONFIRMED}. An order at any other state writes nothing
     * (US-1051 T03).
     *
     * @param order the order, already at its final state
     */
    void noticeConfirmed(OrderEntity order);

    /**
     * Writes {@code PURCHASE_FAILED} for an order that just ended rejected,
     * expired or cancelled for a failed delivery. Any other state writes
     * nothing (US-1051 T03), including a delivered item left unpaid
     * ({@code CANCELLED(HOLD_NOT_SETTLED)}, Q-019).
     *
     * @param order the order, already at its final state
     */
    void noticeFailed(OrderEntity order);
}
