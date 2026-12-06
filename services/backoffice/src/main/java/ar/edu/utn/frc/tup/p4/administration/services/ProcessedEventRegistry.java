package ar.edu.utn.frc.tup.p4.administration.services;

/**
 * Idempotency registry of the reference consumer (US-02 T4).
 */
public interface ProcessedEventRegistry {

    /**
     * Decides whether an event must be processed (no duplicates).
     * @param eventId the unique event identifier.
     * @param paramKey the parameter key affected.
     * @param version the event version, may be null.
     * @return true to process, false for duplicates.
     */
    boolean shouldProcess(String eventId, String paramKey, Integer version);

    /**
     * Number of events accepted so far.
     * @return the accepted event count.
     */
    int processedCount();
}
