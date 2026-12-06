package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Records the outcome of every event the ingestion consumers handle (S7,
 * HU08): the accepted events and the per-team counters behind the ingestion
 * monitor and the freshness report.
 */
public interface IngestionRecorder {

    // The envelope is required for PROCESSED; it may be null for DEAD_LETTERED
    // when the record could not even be parsed.
    /**
     * Records what a consumer did with an event.
     *
     * @param sourceTeam team that published the event, e.g. T02 or T03
     * @param topic Kafka topic the event was read from
     * @param envelope parsed envelope, null when it could not be parsed
     * @param outcome what the consumer did with the event
     */
    void record(String sourceTeam, String topic, EventEnvelope<JsonNode> envelope, IngestionOutcome outcome);

    /**
     * Records a record that could not be ingested (V155): one row with its
     * reason, and one more in the team's DLT counter when it went to the DLT.
     *
     * @param report what is kept of the failed record
     */
    void recordFailure(IngestionFailureReport report);
}
