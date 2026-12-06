package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;

/**
 * Trigger hook invoked when a collective goal reaches its target amount
 * (US-9465, section 8.2).
 */
public interface GoalSettlementTrigger {

    /**
     * Called when a goal reaches its target amount, initiating settlement.
     *
     * @param goal collective goal entity that reached its target amount
     */
    void onTargetReached(GoalEntity goal);
}
