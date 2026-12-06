package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Event types for collective goal notifications published to {@code market.events}
 * (US-9479 T02 / Task-9560).
 */
public enum GoalNotificationType {

    /**
     * Notification published when a collective goal becomes open/published.
     */
    COLLECTIVE_GOAL_PUBLISHED,

    /**
     * Notification published when a collective goal is close to its closing deadline.
     */
    COLLECTIVE_GOAL_CLOSING_SOON,

    /**
     * Notification published when a collective goal is fully funded.
     */
    COLLECTIVE_GOAL_FUNDED,

    /**
     * Notification published when a collective goal fails to reach its target.
     */
    COLLECTIVE_GOAL_FAILED,

    /**
     * Notification published when a collective goal is cancelled.
     */
    COLLECTIVE_GOAL_CANCELLED
}
