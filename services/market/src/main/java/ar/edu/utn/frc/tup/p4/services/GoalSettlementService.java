package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;

/**
 * Settlement of a collective goal that reached its target (US-9474; DEC-029
 * D17, D18, D25): moves it to {@code SETTLING}, asks Accounting for the
 * atomic charge of every held contribution (T01) and applies the answer (T02).
 */
public interface GoalSettlementService extends GoalSettlementTrigger {

    /**
     * Applies {@code COLLECTIVE_PURCHASE_CONFIRMED}: every {@code HELD}
     * contribution becomes {@code CHARGED} and the goal {@code FUNDED}. With
     * an item, each contributor's {@code ITEM_CONFIRMED} is written in the
     * same transaction (T03); with an external benefit, no item is sent and
     * the contributions stay {@code NOT_APPLICABLE}. Either way the goal is
     * then handed to {@link GoalNotificationPublisher} (T05). A goal that is
     * not {@code SETTLING} is logged and left as is.
     *
     * @param goal the locked goal the answer's {@code order_id} resolves to
     */
    void onCollectiveChargeConfirmed(GoalEntity goal);

    /**
     * Applies {@code COLLECTIVE_PURCHASE_REJECTED}: nobody paid, so the goal
     * is recalculated with its {@code HELD} contributions, then the charge is
     * retried, or the goal reopens or fails. A goal that is not
     * {@code SETTLING} is logged and left as is.
     *
     * @param goal the locked goal the answer's {@code order_id} resolves to
     * @param reason Accounting's rejection code, e.g. {@code HOLD_SET_MISMATCH}
     */
    void onCollectiveChargeRejected(GoalEntity goal, String reason);
}
