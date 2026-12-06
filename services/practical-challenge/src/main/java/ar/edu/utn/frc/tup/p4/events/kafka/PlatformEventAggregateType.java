package ar.edu.utn.frc.tup.p4.events.kafka;

/** Local outbox metadata identifying the owning persisted aggregate. */
public enum PlatformEventAggregateType {
    /** Event belongs to a practical challenge. */
    CHALLENGE,
    /** Event belongs to an attempt. */
    ATTEMPT,
    /** Platform-level event, such as the parameter catalog snapshot. */
    CATALOG
}
