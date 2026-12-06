package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Health light of one source team on the ingestion monitor (HU10). Evaluated
 * in this order: STALE, then DEGRADED, otherwise HEALTHY. Not to be confused
 * with the freshness of a read contract card.
 */
public enum IngestionHealthStatus {

    /** Fresh data and an error ratio within the tolerated limit. */
    HEALTHY,

    /** Fresh data, but the error ratio is above the tolerated limit. */
    DEGRADED,

    /** No event within the freshness threshold, or the team never published. */
    STALE
}
