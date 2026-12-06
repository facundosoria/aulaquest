package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionFailureRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * JPA-backed {@link IngestionRecorder} (S7, HU08): stores accepted events in
 * {@code reporting.ingested_event}, keeps the per-team counters in
 * {@code reporting.ingestion_counter} and, since V155, one row per failed
 * record in {@code reporting.ingestion_failure}.
 */
@Service
@RequiredArgsConstructor
public class IngestionRecorderImpl implements IngestionRecorder {

    /** Stored when a legacy envelope carries no producer. */
    static final String UNKNOWN_PRODUCER = "unknown";

    /** Append-only store of the accepted events. */
    private final IngestedEventRepository ingestedEventRepository;

    /** Column length of the envelope identifiers in ingestion_failure. */
    static final int ENVELOPE_FIELD_LENGTH = 100;

    /** Column length of the topic and the record key in ingestion_failure. */
    static final int KEY_LENGTH = 150;

    /** Per-team running totals. */
    private final IngestionCounterRepository ingestionCounterRepository;

    /** Safe isolated initializer for absent team counter rows. */
    private final IngestionCounterInitializer ingestionCounterInitializer;

    /** Records that could not be ingested. */
    private final IngestionFailureRepository ingestionFailureRepository;

    /**
     * Stores the event when processed and adds one to the outcome's counter.
     *
     * @param sourceTeam team that published the event
     * @param topic Kafka topic the event was read from
     * @param envelope parsed envelope, null when it could not be parsed
     * @param outcome what the consumer did with the event
     */
    @Override
    @Transactional
    public void record(String sourceTeam, String topic, EventEnvelope<JsonNode> envelope,
                       IngestionOutcome outcome) {
        switch (outcome) {
            case PROCESSED -> recordProcessed(sourceTeam, topic, envelope);
            case DUPLICATE -> incrementDuplicates(sourceTeam);
            case DEAD_LETTERED -> incrementDeadLettered(sourceTeam);
            default -> throw new IllegalArgumentException("Unsupported ingestion outcome: " + outcome);
        }
    }

    // Same transaction as the consumer's: if the DLT send or anything after it
    // fails, the row goes away with the rolled back counter, and the retry
    // records it again. Only a processing failure leaves dead_lettered alone:
    // that record never reached the DLT.
    /**
     * Stores the failed record and counts it as dead-lettered when it went to the DLT.
     *
     * @param report what is kept of the failed record
     */
    @Override
    @Transactional
    public void recordFailure(IngestionFailureReport report) {
        if (report.deadLettered()) {
            incrementDeadLettered(report.sourceTeam());
        }
        IngestionFailure failure = new IngestionFailure();
        failure.setSourceTeam(report.sourceTeam());
        failure.setTopic(cut(report.topic(), KEY_LENGTH));
        failure.setKafkaPartition(report.partition());
        failure.setKafkaOffset(report.offset());
        failure.setRecordKey(cut(report.recordKey(), KEY_LENGTH));
        failure.setEventId(cut(report.eventId(), ENVELOPE_FIELD_LENGTH));
        failure.setEventType(cut(report.eventType(), ENVELOPE_FIELD_LENGTH));
        failure.setProducer(cut(report.producer(), ENVELOPE_FIELD_LENGTH));
        failure.setOrganizationId(report.organizationId());
        failure.setConsumer(cut(report.consumer(), ENVELOPE_FIELD_LENGTH));
        failure.setReasonCode(report.reason());
        failure.setStage(report.reason().stage());
        failure.setDetail(cut(report.detail(), IngestionFailure.DETAIL_LENGTH));
        failure.setDeadLettered(report.deadLettered());
        failure.setAttempts(Math.max(1, report.attempts()));
        failure.setStatus(IngestionFailureStatus.FAILED);
        failure.setFailedAt(OffsetDateTime.now(ZoneOffset.UTC));
        ingestionFailureRepository.save(failure);
    }

    // A producer controls these values: one longer than its column must not
    // turn a recorded failure into a second, unrecorded one.
    private static String cut(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private void recordProcessed(String sourceTeam, String topic, EventEnvelope<JsonNode> envelope) {
        if (envelope == null) {
            throw new IllegalArgumentException("A processed event needs its envelope");
        }
        final OffsetDateTime receivedAt = OffsetDateTime.now(ZoneOffset.UTC);
        final String eventId = envelope.eventId().toString();
        // The history is append-only and unique per event, and the registry lets an event
        // through once: one already stored is a replay that must be processed again. Its
        // row and its count are already there; the failures it recovers still are not.
        if (!ingestedEventRepository.existsByOrganizationIdAndTopicAndEventId(
                envelope.organizationId(), topic, eventId)) {
            store(sourceTeam, topic, envelope, receivedAt);
        }
        ingestionFailureRepository.markRecovered(sourceTeam, eventId, envelope.organizationId(), receivedAt,
                IngestionFailureStatus.RECOVERED);
    }

    private void store(String sourceTeam, String topic, EventEnvelope<JsonNode> envelope,
                       OffsetDateTime receivedAt) {
        IngestedEvent ingestedEvent = new IngestedEvent();
        ingestedEvent.setEventId(envelope.eventId().toString());
        ingestedEvent.setOrganizationId(envelope.organizationId());
        ingestedEvent.setSourceTeam(sourceTeam);
        ingestedEvent.setTopic(topic);
        ingestedEvent.setEventType(envelope.eventType());
        ingestedEvent.setProducer(envelope.producer() == null ? UNKNOWN_PRODUCER : envelope.producer());
        ingestedEvent.setOccurredAt(occurredAt(envelope, receivedAt));
        ingestedEvent.setReceivedAt(receivedAt);
        ingestedEvent.setPayload(envelope.payload() == null ? null : envelope.payload().toString());
        ingestedEventRepository.save(ingestedEvent);

        incrementProcessed(sourceTeam, receivedAt);
    }

    private void incrementDuplicates(String sourceTeam) {
        int updated = ingestionCounterRepository.incrementDuplicates(sourceTeam);
        if (updated == 0) {
            ingestionCounterInitializer.ensureCounterExists(sourceTeam);
            ingestionCounterRepository.incrementDuplicates(sourceTeam);
        }
    }

    private void incrementDeadLettered(String sourceTeam) {
        int updated = ingestionCounterRepository.incrementDeadLettered(sourceTeam);
        if (updated == 0) {
            ingestionCounterInitializer.ensureCounterExists(sourceTeam);
            ingestionCounterRepository.incrementDeadLettered(sourceTeam);
        }
    }

    private void incrementProcessed(String sourceTeam, OffsetDateTime receivedAt) {
        int updated = ingestionCounterRepository.incrementProcessed(sourceTeam, receivedAt);
        if (updated == 0) {
            ingestionCounterInitializer.ensureCounterExists(sourceTeam);
            ingestionCounterRepository.incrementProcessed(sourceTeam, receivedAt);
        }
    }

    // An invalid timestamp never gets here: the envelope parse fails and the
    // record goes to the DLT. A missing one only leaves the origin time unknown,
    // so the reception instant stands in for it.
    /**
     * Envelope timestamp in UTC, or the reception instant when it is missing.
     *
     * @param envelope parsed envelope
     * @param receivedAt instant the event was accepted
     * @return the instant the event occurred at
     */
    private static OffsetDateTime occurredAt(EventEnvelope<JsonNode> envelope, OffsetDateTime receivedAt) {
        return envelope.timestamp() == null
                ? receivedAt
                : OffsetDateTime.ofInstant(envelope.timestamp(), ZoneOffset.UTC);
    }
}
