package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Defines the future publication states of an outbox event.
 */
public enum OutboxEventStatus {
    /** The event has not been published to the bus. */
    PENDING,
    /** A publisher instance has claimed the event and is publishing it. */
    PUBLISHING,
    /** The event was published successfully. */
    PUBLISHED,
    /** Publishing the event failed. */
    FAILED,
    /** The scheduled deferred event was cancelled before publication. */
    CANCELLED
}
