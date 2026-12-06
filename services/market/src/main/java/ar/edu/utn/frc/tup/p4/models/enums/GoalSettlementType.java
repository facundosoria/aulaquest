package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Settlement operation type for a collective goal (DEC-029, Q-026 #2).
 * Indicates whether the collective purchase confirmation is for a reached goal
 * or a forfeited goal.
 */
public enum GoalSettlementType {

    /**
     * Goal met its target amount; coins are collected to fund the reward.
     */
    GOAL_REACHED,

    /**
     * Goal failed under FORFEIT policy; coins are debited from students
     * and removed from the course economy without funding a reward.
     */
    GOAL_FORFEITED
}
