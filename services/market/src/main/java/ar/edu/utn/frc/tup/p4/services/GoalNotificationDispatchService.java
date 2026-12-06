package ar.edu.utn.frc.tup.p4.services;

/**
 * Service for asynchronously dispatching pending collective goal notification
 * intents into the transactional outbox on {@code market.events}
 * (US-9479 T02 / Task-9560).
 */
public interface GoalNotificationDispatchService {

    /**
     * Scans for a batch of pending goal notification intents, resolves their
     * recipients, writes the corresponding outbox event, and marks the
     * notification as dispatched.
     */
    void dispatchPendingNotifications();
}
