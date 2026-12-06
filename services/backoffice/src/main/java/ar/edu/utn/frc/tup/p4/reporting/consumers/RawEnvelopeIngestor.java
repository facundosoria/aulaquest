package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.common.events.PlatformEventTypes;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EnvelopeProjection;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ingests sources without an agreed payload schema (S7 7.5 and 08-T1: T05,
 * T07, T08 and T10).
 * Only the envelope is validated; the payload is stored as received.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RawEnvelopeIngestor {

    /** Counter of the records dropped without being stored, by team and reason. */
    static final String DROPPED_METRIC = "backoffice.ingestion.dropped";

    /** Description of {@value #DROPPED_METRIC}, shared by every source. */
    static final String DROPPED_DESCRIPTION = "Records dropped without being stored";

    /** Reason tag of an unreadable record of a source filtered by type. */
    static final String REASON_UNREADABLE = "unreadable";

    /** Reason tag of a record rejected by the organization or the course guard. */
    static final String REASON_ORGANIZATION_MISMATCH = "organization_mismatch";

    /** Reason tag of a record whose event type the source does not keep. */
    static final String REASON_TYPE_NOT_ACCEPTED = "type_not_accepted";

    /** Envelope shape, payload kept as raw JSON. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };

    /** JSON mapper used to parse the envelope. */
    private final ObjectMapper objectMapper;

    /** Resolves the event organization from the envelope and Kafka metadata. */
    private final KafkaOrganizationResolver organizationResolver;

    /** Rejects known cross-organization course references. */
    private final CourseOrganizationGuard courseOrganizationGuard;

    /** Idempotency registry used to discard duplicate events. */
    private final ProcessedEventRegistry processedEventRegistry;

    /** Dead Letter Topic publisher for malformed events. */
    private final DeadLetterPublisher deadLetterPublisher;

    /** Accepted events and per-team counters of the ingestion monitor. */
    private final IngestionRecorder ingestionRecorder;

    /** Registry of the dropped-records counter. */
    private final MeterRegistry meterRegistry;

    /** Dropped-records counters already registered, by team and reason. */
    private final Map<String, Counter> droppedCounters = new ConcurrentHashMap<>();

    /**
     * Validates the envelope, discards duplicates and records the outcome.
     *
     * @param record the Kafka record (value = envelope)
     * @param sourceTeam team that publishes the topic, e.g. T08
     * @param consumerName logical consumer name for the idempotency registry
     */
    public void ingest(ConsumerRecord<String, String> record, String sourceTeam, String consumerName) {
        ingest(record, sourceTeam, consumerName, Set.of(), EnvelopeProjection.NONE);
    }

    // Same as the first method, also projecting the payload of the types the
    // projection handles (T08 lives, V51). A payload it cannot use is
    // dead-lettered like a malformed envelope, before its eventId is reserved;
    // the usable ones and every other type are still stored raw as before.
    /**
     * @param record the Kafka record (value = envelope)
     * @param sourceTeam team that publishes the topic, e.g. T08
     * @param consumerName logical consumer name for the idempotency registry
     * @param projection read model fed by some event types of the source
     */
    public void ingest(ConsumerRecord<String, String> record, String sourceTeam, String consumerName,
            EnvelopeProjection projection) {
        ingest(record, sourceTeam, consumerName, Set.of(), projection);
    }

    // Same as the method above, keeping only the given event types. A topic
    // shared by several types (llm.events) keeps only what the Backoffice
    // reads: the rest is dropped before its eventId is reserved and is never
    // stored (ATTEMPT_CLOSED, for one, carries a student transcript).
    /**
     * @param record the Kafka record (value = envelope)
     * @param sourceTeam team that publishes the topic, e.g. T07
     * @param consumerName logical consumer name for the idempotency registry
     * @param acceptedEventTypes event types to store; empty keeps every type
     */
    public void ingest(ConsumerRecord<String, String> record, String sourceTeam, String consumerName,
            Set<String> acceptedEventTypes) {
        ingest(record, sourceTeam, consumerName, acceptedEventTypes, EnvelopeProjection.NONE);
    }

    // Shared flow of the public methods: envelope, type filter, duplicates,
    // projection and outcome, in that order.
    private void ingest(ConsumerRecord<String, String> record, String sourceTeam, String consumerName,
            Set<String> acceptedEventTypes, EnvelopeProjection projection) {
        EventEnvelope<JsonNode> envelope;
        try {
            envelope = objectMapper.readValue(record.value(), ENVELOPE_TYPE);
        } catch (JsonProcessingException e) {
            rejectUnreadable(record, sourceTeam, consumerName, null, acceptedEventTypes,
                    IngestionFailureReason.MALFORMED_ENVELOPE, IngestionFailureDiagnostics.describe(e));
            return;
        }

        String eventId = envelope.eventId() == null ? null : envelope.eventId().toString();
        String eventType = envelope.eventType();
        if (eventId == null || eventType == null) {
            rejectUnreadable(record, sourceTeam, consumerName, envelope, acceptedEventTypes,
                    IngestionFailureReason.MISSING_IDENTIFIERS, null);
            return;
        }

        // A catalog declaration shares the topic of its domain but is not data
        // the Backoffice stores here: it is the catalog consumer's, so it is
        // neither counted nor reserved.
        if (PlatformEventTypes.PARAMETER_CATALOG_DECLARED.equals(eventType)) {
            log.debug("Ignored catalog declaration on {} eventId={}", record.topic(), eventId);
            return;
        }

        // Counted so that a renamed or new type of the producer shows up in
        // Prometheus instead of being ignored without a trace.
        if (!acceptedEventTypes.isEmpty() && !acceptedEventTypes.contains(eventType)) {
            log.debug("Ignored {} eventType={} eventId={}: not read by the Backoffice",
                    record.topic(), eventType, eventId);
            droppedCounter(sourceTeam, REASON_TYPE_NOT_ACCEPTED).increment();
            return;
        }

        try {
            envelope = envelope.withOrganizationId(organizationResolver.resolve(envelope, record));
        } catch (IllegalArgumentException exception) {
            rejectUnreadable(record, sourceTeam, consumerName, envelope, acceptedEventTypes,
                    IngestionFailureReason.ORGANIZATION_MISMATCH, exception.getMessage());
            return;
        }

        if (!courseOrganizationGuard.matchesKnownCourse(envelope.payload(), envelope.organizationId())) {
            rejectUnreadable(record, sourceTeam, consumerName, envelope, acceptedEventTypes,
                    IngestionFailureReason.ORGANIZATION_MISMATCH, "event course does not match the stored organization");
            return;
        }

        // Checked before the eventId is reserved, so a dead-lettered event can
        // be sent again once fixed. It is not stored raw either: the DLT keeps
        // the record, and ingested_event would block the fixed one by its id.
        boolean projected = projection.handles(eventType);
        if (projected && !projection.isUsable(envelope)) {
            log.error("Dead-lettered {} eventType={} eventId={}: unusable payload",
                    record.topic(), eventType, eventId);
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "unusable " + eventType + " payload");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(sourceTeam, consumerName, record,
                    envelope, envelope.organizationId(), IngestionFailureReason.INVALID_PAYLOAD,
                    "unusable " + eventType + " payload"));
            return;
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, eventType,
                record.topic(), consumerName)) {
            log.debug("Discarded duplicate {} eventId={}", record.topic(), eventId);
            ingestionRecorder.record(sourceTeam, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return;
        }

        if (projected) {
            projection.project(envelope);
        }

        log.info("Stored raw {} eventType={} eventId={} (schema not agreed yet)",
                record.topic(), eventType, eventId);
        ingestionRecorder.record(sourceTeam, record.topic(), envelope, IngestionOutcome.PROCESSED);
    }

    // A source filtered by type shares its topic with types the Backoffice must
    // not keep (llm.events: ATTEMPT_CLOSED carries a student transcript). A
    // record we cannot read may be one of those, and the topic DLT belongs to
    // its owner and is read by other groups, so it is only logged and dropped.
    // The drop is still counted in DROPPED_METRIC, metadata only, by cause:
    // unreadable (envelope not parsed or without identifiers) or
    // organization_mismatch (organization or course rejected), so a producer
    // that starts publishing invalid records shows up in Prometheus. Its log is
    // a single WARN: only the organization causes add their safe detail, since
    // the parser detail of a malformed envelope is kept out of the filtered log.
    // A source without filter keeps the ERROR and the DLT, as before. The
    // envelope is null when it could not be read; detail may be null and is a
    // safe diagnostic (IngestionFailureDiagnostics), never a value of the record.
    // Every reason gets here before the organization is trusted, so the failure
    // has none and only the platform sees it.
    private void rejectUnreadable(ConsumerRecord<String, String> record, String sourceTeam, String consumerName,
            EventEnvelope<JsonNode> envelope, Set<String> acceptedEventTypes, IngestionFailureReason reasonCode,
            String detail) {
        String reason = reasonOf(reasonCode);
        if (!acceptedEventTypes.isEmpty()) {
            log.warn("Dropped {} record partition={} offset={} without dead-lettering: {}",
                    record.topic(), record.partition(), record.offset(), filteredReason(reasonCode, reason, detail));
            droppedCounter(sourceTeam, reasonTagOf(reasonCode)).increment();
            return;
        }
        String fullReason = detail == null ? reason : reason + ": " + detail;
        log.error("Dead-lettered {} record partition={} offset={}: {}",
                record.topic(), record.partition(), record.offset(), fullReason);
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(), fullReason);
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(sourceTeam, consumerName, record,
                envelope, null, reasonCode, detail));
    }

    private static String reasonOf(IngestionFailureReason reasonCode) {
        return switch (reasonCode) {
            case MALFORMED_ENVELOPE -> "malformed envelope";
            case MISSING_IDENTIFIERS -> "envelope without eventId/eventType";
            case ORGANIZATION_MISMATCH -> "organization mismatch";
            default -> reasonCode.name();
        };
    }

    // Only the organization causes carry a safe detail into the filtered WARN:
    // the parser detail of a malformed envelope is left out, as before.
    private static String filteredReason(IngestionFailureReason reasonCode, String reason, String detail) {
        if (reasonCode == IngestionFailureReason.ORGANIZATION_MISMATCH && detail != null) {
            return reason + ": " + detail;
        }
        return reason;
    }

    private static String reasonTagOf(IngestionFailureReason reasonCode) {
        return reasonCode == IngestionFailureReason.ORGANIZATION_MISMATCH
                ? REASON_ORGANIZATION_MISMATCH : REASON_UNREADABLE;
    }

    // One registered counter per team and reason, reused for every drop.
    private Counter droppedCounter(String sourceTeam, String reason) {
        return droppedCounters.computeIfAbsent(sourceTeam + "/" + reason,
                key -> droppedCounter(meterRegistry, sourceTeam, reason));
    }

    // The only place that defines the metric, shared with the T05 ingestion.
    /**
     * Registers the dropped-records counter of a team and reason.
     *
     * @param meterRegistry registry of the counter
     * @param sourceTeam team the dropped records belong to, e.g. T07
     * @param reason why they were dropped
     * @return the counter, the same one for the same team and reason
     */
    static Counter droppedCounter(MeterRegistry meterRegistry, String sourceTeam, String reason) {
        return Counter.builder(DROPPED_METRIC)
                .description(DROPPED_DESCRIPTION)
                .tag("source", sourceTeam)
                .tag("reason", reason)
                .register(meterRegistry);
    }
}
