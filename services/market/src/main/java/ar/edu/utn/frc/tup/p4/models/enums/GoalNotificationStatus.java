package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Lifecycle state of a goal notification intent row (US-9479 T02 / Task-9560).
 */
public enum GoalNotificationStatus {

    /**
     * Notification intent is pending recipient resolution and outbox dispatch.
     */
    PENDING,

    /**
     * Notification has been successfully resolved and appended to the
     * transactional outbox.
     */
    DISPATCHED,

    /**
     * Notification has permanently failed due to non-retryable invalid data
     * or exceeding maximum dispatch attempts.
     */
    FAILED
}
