package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * State of a source within the period of the ingestion monitor. Checked in
 * this order: the first that applies wins.
 */
public enum IngestionSourceStatus {

    /** The Backoffice does not ingest the source (flag off or no agreed types). */
    DISABLED,

    /** Enabled, but its listener is missing, stopped or holds no partition. */
    DISCONNECTED,

    /** Connected, with failures of the period that nothing recovered yet. */
    FAILING,

    /** Connected and without open failures, with events accepted in the period. */
    ACTIVE,

    /**
     * Connected and without open failures, but nothing arrived in the period.
     * Not a problem by itself: no expected frequency is configured per source.
     */
    IDLE
}
