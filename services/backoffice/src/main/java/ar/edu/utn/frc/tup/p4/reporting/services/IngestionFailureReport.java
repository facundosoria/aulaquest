package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.UUID;

/**
 * What the ingestion monitor keeps of a record that could not be ingested
 * (V155). Built by the consumers when they reject a record, and by the error
 * handler when the processing retries run out.
 *
 * @param sourceTeam team that publishes the topic, e.g. T03
 * @param consumer logical name of the consumer
 * @param topic topic the record was read from
 * @param partition Kafka partition of the record
 * @param offset Kafka offset of the record
 * @param recordKey Kafka key, null when it had none
 * @param eventId eventId of the envelope, null when it could not be read
 * @param eventType eventType of the envelope, null when it could not be read
 * @param producer producer of the envelope, null when it could not be read
 * @param organizationId organization resolved for the record, null when it could not be resolved
 * @param reason why the record failed
 * @param detail safe diagnostic, never a value of the record (see {@link IngestionFailureDiagnostics}), may be null
 * @param deadLettered whether the record was sent to the DLT
 * @param attempts deliveries made before giving up
 */
@SuppressWarnings("PMD.CommentSize")
public record IngestionFailureReport(
        String sourceTeam,
        String consumer,
        String topic,
        int partition,
        long offset,
        String recordKey,
        String eventId,
        String eventType,
        String producer,
        UUID organizationId,
        IngestionFailureReason reason,
        String detail,
        boolean deadLettered,
        int attempts) {

    /**
     * A record the consumer rejected and sent to the DLT on its first delivery.
     *
     * @param sourceTeam team that publishes the topic
     * @param consumer logical name of the consumer
     * @param record the rejected record
     * @param envelope parsed envelope, null when it could not be parsed
     * @param organizationId organization resolved for the record; null when the record was rejected
     *        before its organization was resolved, or because it did not match its trusted context
     * @param reason why the record was rejected
     * @param detail safe diagnostic, may be null
     * @return the report
     */
    public static IngestionFailureReport deadLettered(String sourceTeam, String consumer,
            ConsumerRecord<String, String> record, EventEnvelope<JsonNode> envelope, UUID organizationId,
            IngestionFailureReason reason, String detail) {
        return new IngestionFailureReport(sourceTeam, consumer, record.topic(), record.partition(),
                record.offset(), record.key(), eventIdOf(envelope), envelope == null ? null : envelope.eventType(),
                envelope == null ? null : envelope.producer(), organizationId, reason, detail, true, 1);
    }

    private static String eventIdOf(EventEnvelope<JsonNode> envelope) {
        return envelope == null || envelope.eventId() == null ? null : envelope.eventId().toString();
    }
}
