package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;

/**
 * Orchestrates saga step 3 (US-138 T05, the pivot step; US-138 T07, D1/D6):
 * confirming the coin debit with Banco for a provisioned order and closing
 * the order. Exposes {@link #applyConfirmResult} as its own seam, so
 * {@code AccountingHoldEventHandler} calls it directly once Banco's
 * {@code HOLD_CONFIRMED} answer arrives asynchronously.
 */
public interface OrderConfirmationService {

    /**
     * Guards the order at {@code ITEM_PROVISIONED} and writes the
     * fire-and-forget {@code HOLD_CONFIRM_REQUESTED} outbox command, inside
     * the same transaction as the guard (US-138 T07, D1). Banco's answer
     * arrives later, asynchronously, through {@code AccountingHoldEventHandler}.
     *
     * @param orderId persisted order identifier, expected at
     *                {@code ITEM_PROVISIONED}
     */
    void confirmOrder(Long orderId);

    /**
     * Applies a Banco confirm result to the order, guarded and idempotent:
     * a missing order or one not currently at {@code ITEM_PROVISIONED} is
     * ignored and logged, never thrown.
     *
     * @param orderId persisted order identifier
     * @param result Banco's answer: {@code Confirmed} or {@code Failed}
     */
    void applyConfirmResult(Long orderId, BankHoldConfirmResultDto result);

    /**
     * Verifies a provisioned purchase after expiry or confirm rejection.
     * Network I/O runs outside database transactions. A committed hold
     * confirms; matched pending or released holds compensate. Unresolved
     * verification retries until its cutoff, then marks ADMIN review.
     * Every outcome rechecks the original order and hold snapshot.
     *
     * @param orderId persisted order identifier
     */
    void reconcileHoldStatus(Long orderId);
}
