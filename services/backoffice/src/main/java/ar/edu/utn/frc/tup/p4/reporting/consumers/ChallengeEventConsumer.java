package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.common.events.PlatformEventTypes;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.ChallengeCompletedPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/**
 * Consumer of {@code challenges.events} (T03), US-08 T2a/T3/T4 and S7 7.1.
 * Topic and group come from the {@code ingestion.*} properties. Records of
 * practice-service (T05) go to {@link PracticeChallengeIngestor}; records of
 * any other producer are skipped.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChallengeEventConsumer {

    /** eventType of an attempt closed with a verdict. */
    private static final String EVENT_TYPE_CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** eventType of an attempt closed without a verdict. */
    private static final String EVENT_TYPE_CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    // An explicit list, not a pattern like the T05 one, so another tema-03-...
    // service is never counted as the engine. theme-02-challenge-engine goes
    // away with the legacy names of the parsers, once T03 signs C8.
    /**
     * Producers of the challenge engine (T03), lower case: the current one and
     * the one it used until 2026-10-04.
     */
    private static final Set<String> ENGINE_PRODUCERS =
            Set.of("tema-03-challenges-service", "theme-02-challenge-engine");

    /** Diagnostic of a CHALLENGE_COMPLETED without payload or with a JSON null one. */
    static final String MISSING_PAYLOAD = "payload is missing or null";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "challenges-results-consumer";

    /** Source team code recorded in the ingestion counters (challenges). */
    static final String SOURCE_TEAM = "T03";

    /** Reason tag of a record of another producer on the shared topic. */
    static final String REASON_PRODUCER_NOT_ACCEPTED = "producer_not_accepted";

    /** Envelope shape, payload left as {@link JsonNode} until eventType is known. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };

    /** JSON mapper used to parse the typed envelope and the payload. */
    private final ObjectMapper objectMapper;

    /** Resolves the event organization from the envelope and Kafka metadata. */
    private final KafkaOrganizationResolver organizationResolver;

    /** Rejects known cross-organization course references. */
    private final CourseOrganizationGuard courseOrganizationGuard;

    /** Idempotency registry used to discard duplicate events (US-08 T3). */
    private final ProcessedEventRegistry processedEventRegistry;

    /** Dead Letter Topic publisher for malformed events (US-08 T4). */
    private final DeadLetterPublisher deadLetterPublisher;

    /** Accepted events and per-team counters of the ingestion monitor. */
    private final IngestionRecorder ingestionRecorder;

    /** Ingestion of the practical challenge (T05) records found on this topic (08-T1). */
    private final PracticeChallengeIngestor practiceChallengeIngestor;

    /** Registry of the dropped-records counter of the skipped producers. */
    private final MeterRegistry meterRegistry;

    // One transaction for the dedup row, the handling and the ingestion
    // counters: if the DLT publish, the processing or the recorder fails, the
    // eventId is rolled back with them and the redelivery is handled again
    // instead of being discarded as a duplicate.
    /**
     * Handles a raw Kafka record from {@code challenges.events}.
     *
     * @param record the Kafka record (key = userId, value = envelope)
     */
    @KafkaListener(
            topics = "${ingestion.topics.challenges-events}",
            groupId = "${ingestion.consumer.group-id}")
    @Transactional
    public void onChallengeEvent(ConsumerRecord<String, String> record) {
        EventEnvelope<JsonNode> envelope;
        try {
            envelope = objectMapper.readValue(record.value(), ENVELOPE_TYPE);
        } catch (JsonProcessingException e) {
            String diagnostic = IngestionFailureDiagnostics.describe(e);
            log.error("Malformed envelope on {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), diagnostic);
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "malformed envelope: " + e.getOriginalMessage());
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, null, null,
                    IngestionFailureReason.MALFORMED_ENVELOPE, diagnostic));
            return;
        }

        // practice-service (T05) publishes on this topic too: its records are
        // not challenge engine results and must not be counted as T03.
        if (practiceChallengeIngestor.isPracticeProducer(envelope.producer())) {
            practiceChallengeIngestor.ingest(record);
            return;
        }

        if (!acceptsProducer(record, envelope)) {
            return;
        }

        // A catalog declaration of T03 shares this topic but is not a challenge
        // result: it is a global event that travels without organization, so it
        // is skipped before the organization is resolved, deduplication and the
        // ingestion counters.
        if (PlatformEventTypes.PARAMETER_CATALOG_DECLARED.equals(envelope.eventType())) {
            log.debug("Ignored catalog declaration on {} eventId={}", record.topic(), envelope.eventId());
            return;
        }

        envelope = withTrustedOrganizationOrDeadLetter(record, envelope);
        if (envelope == null) {
            return;
        }

        if (!hasIdentifiersOrDeadLetter(record, envelope)) {
            return;
        }
        String eventId = envelope.eventId().toString();
        String eventType = envelope.eventType();

        // Read before the eventId is reserved, as RawEnvelopeIngestor does: a
        // dead-lettered result can then be sent again once fixed, instead of
        // being discarded as a duplicate of the broken one.
        ChallengeCompletedPayload completed = null;
        if (EVENT_TYPE_CHALLENGE_COMPLETED.equals(eventType)) {
            completed = completedPayloadOrDeadLetter(record, envelope);
            if (completed == null) {
                return;
            }
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, eventType,
                record.topic(), CONSUMER_NAME)) {
            log.debug("Discarded duplicate challenges.events eventId={}", eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return;
        }

        if (completed != null) {
            // The engine payload no longer carries xpGanada (it moved to
            // resources.xp), so only the course is logged
            log.info("Accepted {} eventId={} eventVersion={} courseId={}",
                    EVENT_TYPE_CHALLENGE_COMPLETED, eventId, envelope.eventVersion(), completed.courseId());
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
        } else if (EVENT_TYPE_CHALLENGE_ABORTED.equals(eventType)) {
            // Cancelled, expired or abandoned. Stored like a completed one: the
            // projector counts it as activity without a verdict
            log.info("Accepted {} eventId={} eventVersion={}", EVENT_TYPE_CHALLENGE_ABORTED, eventId,
                    envelope.eventVersion());
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
        } else {
            log.warn("Unhandled challenges.events eventType '{}' (eventId={})", eventType, eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
        }
    }

    // The platform envelope (contratos-kafka) always names its producer, and
    // the engine sent one before 2026-10-04 too: without it the record cannot
    // be attributed, so it is malformed like one without eventId. Any other
    // producer on the topic is not ours to count: it is skipped, not
    // dead-lettered, because the record itself is not malformed. The skip is
    // counted by cause, so a new producer on the shared topic is visible
    // without counting it as a T03 result.
    private boolean acceptsProducer(ConsumerRecord<String, String> record, EventEnvelope<JsonNode> envelope) {
        String producer = envelope.producer();
        if (producer == null || producer.isBlank()) {
            log.error("Envelope without producer on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), "envelope without producer");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, null,
                    IngestionFailureReason.MISSING_PRODUCER, null));
            return false;
        }
        // eventType and eventId in the log make a renamed producer easy to spot,
        // as when the engine changed its own on 2026-10-04
        if (!isEngineProducer(producer)) {
            log.warn("Skipped challenges.events record of unknown producer '{}' eventType={} eventId={} "
                    + "partition={} offset={}", producer, envelope.eventType(), envelope.eventId(),
                    record.partition(), record.offset());
            RawEnvelopeIngestor.droppedCounter(meterRegistry, SOURCE_TEAM, REASON_PRODUCER_NOT_ACCEPTED)
                    .increment();
            return false;
        }
        return true;
    }

    // Null when the record was dead-lettered: the caller stops there. The
    // failure keeps no organization, since the one of the record is disputed.
    private EventEnvelope<JsonNode> withTrustedOrganizationOrDeadLetter(ConsumerRecord<String, String> record,
            EventEnvelope<JsonNode> envelope) {
        EventEnvelope<JsonNode> resolved;
        try {
            resolved = envelope.withOrganizationId(organizationResolver.resolve(envelope, record));
        } catch (IllegalArgumentException exception) {
            log.error("Invalid organization context on {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), exception.getMessage());
            deadLetterOrganizationMismatch(record, envelope, "event organization does not match its trusted context",
                    exception.getMessage());
            return null;
        }
        if (!courseOrganizationGuard.matchesKnownCourse(resolved.payload(), resolved.organizationId())) {
            log.error("Challenge event organization conflicts with its stored course ownership on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterOrganizationMismatch(record, resolved, "event course does not match the stored organization", null);
            return null;
        }
        return resolved;
    }

    // False when the record was dead-lettered: the caller stops there.
    private boolean hasIdentifiersOrDeadLetter(ConsumerRecord<String, String> record,
            EventEnvelope<JsonNode> envelope) {
        if (envelope.eventId() != null && envelope.eventType() != null) {
            return true;
        }
        log.error("Envelope without eventId/eventType on {} partition={} offset={}",
                record.topic(), record.partition(), record.offset());
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                "envelope without eventId/eventType");
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                IngestionFailureReason.MISSING_IDENTIFIERS, null));
        return false;
    }

    // The DLT keeps the cause for whoever replays it; the failure row keeps
    // only the fixed reason, as the monitor shows it.
    private void deadLetterOrganizationMismatch(ConsumerRecord<String, String> record,
            EventEnvelope<JsonNode> envelope, String reason, String cause) {
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                cause == null ? reason : reason + ": " + cause);
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                SOURCE_TEAM, CONSUMER_NAME, record, envelope, null,
                IngestionFailureReason.ORGANIZATION_MISMATCH, reason));
    }

    /**
     * Tells whether an envelope was published by the challenge engine (T03).
     *
     * @param producer producer of the envelope, may be null
     * @return true for the engine's current or legacy producer
     */
    static boolean isEngineProducer(String producer) {
        return producer != null && ENGINE_PRODUCERS.contains(producer.strip().toLowerCase(Locale.ROOT));
    }

    // Null when the payload was dead-lettered: the caller stops there.
    // treeToValue returns null without throwing for a missing payload and for
    // a JSON null, so both are rejected before it, by the same path.
    private ChallengeCompletedPayload completedPayloadOrDeadLetter(ConsumerRecord<String, String> record,
            EventEnvelope<JsonNode> envelope) {
        JsonNode payload = envelope.payload();
        if (payload == null || payload.isNull() || payload.isMissingNode()) {
            deadLetterPayload(record, envelope, MISSING_PAYLOAD, MISSING_PAYLOAD);
            return null;
        }
        try {
            return objectMapper.treeToValue(payload, ChallengeCompletedPayload.class);
        } catch (JsonProcessingException e) {
            deadLetterPayload(record, envelope, IngestionFailureDiagnostics.describe(e), e.getOriginalMessage());
            return null;
        }
    }

    // The DLT reason keeps the parser message, as before: the DLT already
    // holds the whole record. The log and the failure row only get the safe
    // diagnostic.
    private void deadLetterPayload(ConsumerRecord<String, String> record, EventEnvelope<JsonNode> envelope,
            String diagnostic, String dltDetail) {
        String eventId = envelope.eventId().toString();
        log.error("Malformed payload for {} eventId={}: {}", EVENT_TYPE_CHALLENGE_COMPLETED, eventId, diagnostic);
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                "malformed payload for eventId=" + eventId + ": " + dltDetail);
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                IngestionFailureReason.INVALID_PAYLOAD, diagnostic));
    }
}
