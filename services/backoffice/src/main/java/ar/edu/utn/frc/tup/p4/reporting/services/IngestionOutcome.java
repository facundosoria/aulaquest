package ar.edu.utn.frc.tup.p4.reporting.services;

/**
 * What a consumer did with an incoming event (S7, HU08).
 */
public enum IngestionOutcome {

    /** Accepted: stored in {@code ingested_event} and counted as processed. */
    PROCESSED,

    /** Redelivery discarded by the eventId deduplication. */
    DUPLICATE,

    /** Malformed event forwarded to the Dead Letter Topic. */
    DEAD_LETTERED
}
