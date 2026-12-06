package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Processing state of an auction notice row (US-8395 / Task-11471).
 */
public enum AuctionNoticeStatus {

    /**
     * Recorded with the business change; its recipients are resolved and its
     * outbox row written by the notice dispatcher.
     */
    PENDING,

    /**
     * Its outbox row is written; the relay delivers it with the same
     * {@code event_id}.
     */
    DISPATCHED,

    /**
     * Gave up after a non-retryable failure or the maximum attempts.
     */
    FAILED
}
