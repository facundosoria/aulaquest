package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Step of the ingestion where a record failed (ingestion monitor, V155).
 */
public enum IngestionFailureStage {

    /** The envelope could not be read, or lacks a field every event needs. */
    ENVELOPE,

    /** The envelope was read but its payload is not usable for its event type. */
    PAYLOAD,

    /** The record was valid but its handling threw until the retries ran out. */
    PROCESSING
}
