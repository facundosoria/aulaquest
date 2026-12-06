package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Current state of an ingestion failure (ingestion monitor, V155).
 */
public enum IngestionFailureStatus {

    /** Nothing processed the event afterwards: its data is missing. */
    FAILED,

    /** The same eventId of the same team was processed after the failure. */
    RECOVERED
}
