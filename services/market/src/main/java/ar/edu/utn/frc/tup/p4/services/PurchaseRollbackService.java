package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;

/**
 * Rollback port of a direct purchase (US-7697 T03, seam to T04).
 */
public interface PurchaseRollbackService {

    /**
     * Undoes a direct purchase waiting at {@code ITEM_PROVISION_REQUESTED}
     * or {@code ITEM_PROVISIONED}; any other state is a logged no-op.
     * Cancels, frees stock and requests item revocation and hold release.
     * Callers reconcile first when a confirm might have been sent. Late
     * credit compensates directly because its confirm was never requested.
     * An item purchase lacking its original UUID is marked for ADMIN review
     * while its state and reservations remain unchanged.
     * Joins the caller's transaction when one is active.
     *
     * @param orderId persisted order identifier
     * @param reason the cancellation cause to record
     */
    void rollback(Long orderId, OrderCancellationReason reason);

    /**
     * Compensates after an authoritative hold release or expiry event.
     * Does not request another hold release or query Accounting.
     *
     * @param orderId persisted order identifier
     * @param reason cancellation cause
     */
    void rollbackAfterHoldRelease(Long orderId, OrderCancellationReason reason);
}
