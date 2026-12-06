package ar.edu.utn.frc.tup.p4.services;

/**
 * Orchestrates saga step 2 (US-138 T04, US-7697 T01): after
 * {@code HOLD_CREATED}, Mercado publishes {@code ITEM_CONFIRMED} on
 * {@code market.events}; Accounting answers {@code ITEM_CREDITED}, which
 * moves the order to {@code ITEM_PROVISIONED} and requests the hold
 * confirmation. A {@code LIFE} confirms its hold directly, without
 * {@code ITEM_CONFIRMED} (transitional until US-7697 T08). A missing offer
 * compensates the order to {@code CANCELLED} (HD4).
 */
public interface OrderItemProvisionService {

    /**
     * Transitions the order {@code HOLD_GRANTED -> ITEM_PROVISION_REQUESTED}
     * and, in the same transaction, writes {@code ITEM_CONFIRMED} to the
     * outbox; a {@code LIFE} confirms its hold directly, and a missing offer
     * compensates.
     *
     * @param orderId persisted order identifier, already at
     *                {@code HOLD_GRANTED}
     */
    void requestProvision(Long orderId);

    /**
     * Applies Accounting's {@code ITEM_CREDITED} answer, guarded and
     * idempotent (HD4): moves the order
     * {@code ITEM_PROVISION_REQUESTED -> ITEM_PROVISIONED} and marks it
     * for off-thread membership revalidation and confirmation (Task #14242).
     * A missing order, or one not currently at
     * {@code ITEM_PROVISION_REQUESTED}, is ignored and logged, never thrown.
     *
     * @param orderId persisted order identifier
     */
    void applyItemCredited(Long orderId);

    /**
     * Runs the compensation sub-saga (HD4): releases the Banco hold
     * best-effort and transitions the order to {@code CANCELLED}, then
     * releases any reserved stock and writes the {@code PURCHASE_FAILED}
     * notice (US-1051 T02).
     *
     * @param orderId persisted order identifier
     * @param reasonCode Mercado-owned code explaining the compensation
     */
    void failProvision(Long orderId, String reasonCode);

    /**
     * Applies Accounting's {@code ITEM_CREDIT_FAILED} event (US-7697 T05):
     * cancels the order with {@code ITEM_CREDIT_FAILED}, releases reserved
     * stock, writes the failure notice, and requests hold release with
     * {@code PURCHASE_NOT_COMPLETED}, with ZERO item revocation.
     * Guarded and idempotent: an order not currently at
     * {@code ITEM_PROVISION_REQUESTED} is ignored and logged.
     *
     * @param orderId persisted order identifier
     * @param reasonCode Accounting failure reason code for logging
     */
    void applyItemCreditFailed(Long orderId, String reasonCode);
}
