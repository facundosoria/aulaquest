package ar.edu.utn.frc.tup.p4.services;

/**
 * Rolls back direct purchases that missed their confirmation deadline
 * (US-7697 T03, Propuesta C: "the deadline prevents; the rollback
 * guarantees"). Invoked once per confirmation deadline job tick; one
 * order's failure never aborts the batch.
 */
public interface ConfirmationDeadlineService {

    /**
     * Selects one bounded, keyset-paged batch of orders at
     * {@code ITEM_PROVISION_REQUESTED} or {@code ITEM_PROVISIONED} past their
     * deadline. Requested orders go directly to {@link PurchaseRollbackService};
     * provisioned orders first verify their hold through
     * {@link OrderConfirmationService#reconcileHoldStatus}. A failure is
     * logged and skipped; the remaining orders of the page are still
     * attempted.
     */
    void rollBackOverdueOrders();
}
