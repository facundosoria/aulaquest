package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes Roadmap's mandatory availability events with the wellbeing consumer group.
 *
 * <p>Roadmap owns the number of mandatory and optional challenges available to the student. The
 * event is emitted immediately when the student changes something and by the daily recalculation
 * for the rest; it is at-least-once, so the event id is stored before the offset is acknowledged and
 * the latest {@code occurred_at} wins inside the signal store.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRoadmapListener {


    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Event carrying the mandatory and optional availability counters. */
    private static final String MANDATORY_AVAILABILITY_CHANGED = "ROADMAP_MANDATORY_AVAILABILITY_CHANGED";

    /** Payload field carrying the student. */
    private static final FieldAliases STUDENT_ID =
            new FieldAliases("student_id", "studentId");

    /** Payload field carrying the course cohort. */
    private static final FieldAliases COURSE_ID =
            new FieldAliases("course_cohort_id", "course_id", "courseCohortId", "courseId");

    /** Payload field carrying the completed mandatory challenges. */
    private static final FieldAliases MANDATORY_COMPLETED =
            new FieldAliases("mandatory_completed_count", "mandatoryCompletedCount");

    /** Payload field carrying the available mandatory challenges. */
    private static final FieldAliases MANDATORY_AVAILABLE =
            new FieldAliases("mandatory_available_count", "mandatoryAvailableCount");

    /** Payload field carrying the available optional challenges. */
    private static final FieldAliases OPTIONAL_AVAILABLE =
            new FieldAliases("optional_available_count", "optionalAvailableCount");

    /** Payload field carrying the moment the counters changed. */
    private static final FieldAliases OCCURRED_AT =
            new FieldAliases("occurred_at", "occurredAt");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingRoadmapListener.class);

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Idempotency store. */
    private final WellbeingProcessedEventRepository processedEventRepository;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param reader contract reader.
     * @param signals signal ingestion.
     * @param processedEvents idempotency store.
     * @param serviceClock clock.
     */
    public WellbeingRoadmapListener(final ContractEventReader reader, final WellbeingSignalService signals,
                                    final WellbeingProcessedEventRepository processedEvents,
                                    final Clock serviceClock) {
        this.eventReader = reader;
        this.signalService = signals;
        this.processedEventRepository = processedEvents;
        this.clock = serviceClock;
    }

    /**
     * Consumes one Roadmap event.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.roadmap-events:roadmap.events}",
            groupId = "${app.kafka.consumer.bienestar.roadmap-group:tpi-notifications-bienestar-roadmap}")
    public void onRoadmapEvent(final String payload, final Acknowledgment acknowledgment) {
        final ContractEnvelope envelope = read(payload);
        if (!MANDATORY_AVAILABILITY_CHANGED.equals(envelope.eventType())) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Discarding {} with unsupported eventVersion {}", envelope.eventType(),
                    envelope.eventVersion());
            acknowledgment.acknowledge();
            return;
        }
        final UUID eventId = requireId(envelope);
        if (processedEventRepository.existsById(eventId)) {
            acknowledgment.acknowledge();
            return;
        }
        final ContractPayload body = envelope.payload();
        final UUID studentId = body.uuid(STUDENT_ID);
        final UUID courseId = body.uuid(COURSE_ID);
        if (studentId == null || courseId == null) {
            throw new CorruptWellbeingEventException(
                    envelope.eventType() + " is missing the student or the course");
        }
        final int completed = requiredInt(body, MANDATORY_COMPLETED);
        final int available = requiredInt(body, MANDATORY_AVAILABLE);
        final int optional = requiredInt(body, OPTIONAL_AVAILABLE);
        final Instant occurredAt = occurredAt(envelope, body);
        signalService.recordProgress(studentId, courseId, completed, available, optional, occurredAt);
        processedEventRepository.save(new WellbeingProcessedEvent(eventId, clock.instant()));
        acknowledgment.acknowledge();
    }

    private Instant occurredAt(final ContractEnvelope envelope, final ContractPayload body) {
        final Instant fromPayload = body.instant(OCCURRED_AT);
        if (fromPayload != null) {
            return fromPayload;
        }
        return envelope.timestamp() == null ? clock.instant() : envelope.timestamp();
    }

    private static int requiredInt(final ContractPayload body, final FieldAliases aliases) {
        final JsonNode value = body.node(aliases);
        if (value == null || value.isNull() || !value.canConvertToInt()) {
            throw new CorruptWellbeingEventException(
                    "ROADMAP_MANDATORY_AVAILABILITY_CHANGED is missing " + aliases.canonical());
        }
        return value.intValue();
    }

    private ContractEnvelope read(final String payload) {
        try {
            final ContractEnvelope envelope = eventReader.read(payload);
            if (envelope.eventType() == null || envelope.eventType().isBlank()) {
                throw new CorruptWellbeingEventException("event_type is missing");
            }
            return envelope;
        } catch (JsonProcessingException notJson) {
            throw new CorruptWellbeingEventException("the record is not a JSON envelope", notJson);
        }
    }

    private static UUID requireId(final ContractEnvelope envelope) {
        if (envelope.eventId() == null) {
            throw new CorruptWellbeingEventException("event_id is missing");
        }
        return envelope.eventId();
    }
}
