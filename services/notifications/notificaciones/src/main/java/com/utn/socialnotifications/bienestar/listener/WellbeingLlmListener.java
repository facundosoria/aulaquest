package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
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
 * Consumes tutor evaluations with the wellbeing consumer group.
 *
 * <p>The real contract keys every evaluation by {@code attempt_id}, carries the course and the
 * learner, and never carries the challenge. Issued, corrected, deferred and not-evaluated outcomes
 * all land in the same row, so the average always uses the newest version of each attempt. A
 * not-evaluated outcome means the evaluation produced no usable score and is excluded from the
 * average, exactly like a pending one.</p>
 *
 * <p>{@code SCORE_CORRECTED} is handled although the AI group still keeps it disabled by default;
 * when they enable it, no change is needed here.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingLlmListener {


    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Issued evaluation event. */
    private static final String SCORE_CALCULATED = "SCORE_CALCULATED";

    /** Deferred evaluation event. */
    private static final String SCORE_DEFERRED = "SCORE_DEFERRED";

    /** Evaluation finished without a usable score. */
    private static final String SCORE_NOT_EVALUATED = "SCORE_NOT_EVALUATED";

    /** Deferred evaluation that exhausted its retries. */
    private static final String SCORE_DEFERRED_RETRY_EXHAUSTED = "SCORE_DEFERRED_RETRY_EXHAUSTED";

    /** An already issued score was corrected. */
    private static final String SCORE_CORRECTED = "SCORE_CORRECTED";

    /** Payload field carrying the student. */
    private static final FieldAliases LEARNER_ID =
            new FieldAliases("learner_id", "student_id", "learnerId", "studentId");

    /** Payload field carrying the attempt. */
    private static final FieldAliases ATTEMPT_ID =
            new FieldAliases("attempt_id", "submission_id", "attemptId", "submissionId");

    /** Payload field carrying the course. */
    private static final FieldAliases COURSE_ID =
            new FieldAliases("course_cohort_id", "course_id", "courseCohortId", "courseId");

    /** Payload field carrying the score. */
    private static final FieldAliases SCORE = new FieldAliases("score");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingLlmListener.class);

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Idempotency store, kept apart from the shared one. */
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
    public WellbeingLlmListener(final ContractEventReader reader, final WellbeingSignalService signals,
                                final WellbeingProcessedEventRepository processedEvents,
                                final Clock serviceClock) {
        this.eventReader = reader;
        this.signalService = signals;
        this.processedEventRepository = processedEvents;
        this.clock = serviceClock;
    }

    /**
     * Consumes one LLM evaluation event.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @KafkaListener(topics = "${app.kafka.topics.llm-events}",
            groupId = "${app.kafka.consumer.bienestar.llm-group:tpi-notifications-bienestar-llm}")
    @Transactional
    public void onLlmEvent(final String payload, final Acknowledgment acknowledgment) {
        final ContractEnvelope envelope = read(payload);
        final AiScoreStatus status = statusOf(envelope.eventType());
        if (status == null) {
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
        final UUID studentId = envelope.payload().uuid(LEARNER_ID);
        final UUID courseId = envelope.payload().uuid(COURSE_ID);
        final String attemptId = envelope.payload().text(ATTEMPT_ID);
        if (studentId == null || courseId == null || attemptId == null) {
            throw new CorruptWellbeingEventException(
                    envelope.eventType() + " is missing the student, the course or the attempt");
        }
        final Integer score = readScore(envelope.payload().node(SCORE));
        if (isScored(status) && score == null) {
            throw new CorruptWellbeingEventException(envelope.eventType() + " is missing the score");
        }
        final Instant occurredAt = envelope.timestamp() == null ? clock.instant() : envelope.timestamp();
        signalService.recordAiScore(studentId, courseId, attemptId, score, status, occurredAt);
        processedEventRepository.save(new WellbeingProcessedEvent(eventId, clock.instant()));
        acknowledgment.acknowledge();
    }

    private static AiScoreStatus statusOf(final String eventType) {
        if (SCORE_CALCULATED.equals(eventType)) {
            return AiScoreStatus.EMITTED;
        }
        if (SCORE_DEFERRED.equals(eventType)) {
            return AiScoreStatus.PENDING;
        }
        if (SCORE_NOT_EVALUATED.equals(eventType) || SCORE_DEFERRED_RETRY_EXHAUSTED.equals(eventType)) {
            return AiScoreStatus.NOT_EVALUATED;
        }
        if (SCORE_CORRECTED.equals(eventType)) {
            return AiScoreStatus.MODIFIED;
        }
        return null;
    }

    private static boolean isScored(final AiScoreStatus status) {
        return status == AiScoreStatus.EMITTED || status == AiScoreStatus.MODIFIED;
    }

    private static Integer readScore(final JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asInt();
        }
        try {
            return Integer.valueOf(node.asText());
        } catch (NumberFormatException notANumber) {
            return null;
        }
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
