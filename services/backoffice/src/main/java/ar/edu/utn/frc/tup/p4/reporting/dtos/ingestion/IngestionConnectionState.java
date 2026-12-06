package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * State of the Kafka listener that reads a source, seen from this instance
 * of the Backoffice (ingestion monitor).
 */
public enum IngestionConnectionState {

    /** The listener runs and holds at least one partition of the topic. */
    CONNECTED,

    /**
     * The listener runs but holds no partition: it is starting, the broker is
     * unreachable, the topic does not exist, or another instance of the group
     * holds every partition.
     */
    NO_PARTITIONS,

    /** The listener exists but is stopped. */
    STOPPED,

    /** No listener reads the topic in this instance (the source is disabled). */
    NO_LISTENER
}
