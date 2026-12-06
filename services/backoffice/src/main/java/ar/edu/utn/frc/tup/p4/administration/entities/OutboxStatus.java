package ar.edu.utn.frc.tup.p4.administration.entities;

/**
 * Publication state of a Transactional Outbox row.
 */
public enum OutboxStatus {

    /** The row has not been published to Kafka yet. */
    PENDING,

    /** The broker acknowledged the event. */
    PUBLISHED,

    /** Retry budget exhausted: forwarded to the Dead Letter Topic. */
    DEAD_LETTER
}
