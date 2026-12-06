package ar.edu.utn.frc.tup.p4.reporting.services;

/**
 * Publishes malformed events consumed from a reporting ingestion topic to
 * that topic's Dead Letter Topic (US-08 T4), instead of dropping them.
 */
public interface DeadLetterPublisher {

    // The DLT is derived from sourceTopic and the send does not block the
    // source partition. The reason says why the record was rejected (parse
    // failure, missing field, etc.).
    /**
     * Sends a record that failed to parse or validate to its Dead Letter Topic.
     *
     * @param sourceTopic topic the malformed record was consumed from
     * @param key Kafka key of the original record, may be null
     * @param value raw Kafka value of the original record
     * @param reason short, human-readable rejection reason
     */
    void publish(String sourceTopic, String key, String value, String reason);
}
