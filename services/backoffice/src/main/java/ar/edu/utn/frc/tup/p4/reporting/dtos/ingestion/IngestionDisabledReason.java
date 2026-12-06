package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Why the Backoffice does not ingest a source it knows (ingestion monitor).
 */
public enum IngestionDisabledReason {

    /** The ingestion.sources.tXX.enabled flag of the source is off. */
    FLAG_OFF,

    /** The flag is on but no event type of the source is agreed (T05, contract C5). */
    NO_AGREED_EVENT_TYPES
}
