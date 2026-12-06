package ar.edu.utn.frc.tup.p4.services;

/**
 * Fails the goal item deliveries Accounting never answered (US-9474 T04;
 * DEC-029, Q-026 #9): Accounting emits no {@code ITEM_CREDIT_FAILED} today, so
 * a lost delivery is detected by its deadline. Invoked once per tick of the
 * item delivery deadline job; nothing is retried.
 */
public interface GoalItemDeliveryTimeoutService {

    /**
     * Moves one bounded batch of contributions in {@code ITEM_REQUESTED} past
     * {@code item_requested_at + market.goals.item-credit-timeout} to
     * {@code ITEM_FAILED}, each in its own transaction. A contribution another
     * instance or an {@code ITEM_CREDITED} changed first is skipped; one
     * failure never aborts the rest of the batch.
     */
    void failOverdueDeliveries();
}
