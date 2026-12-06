package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes challenge events with the wellbeing consumer group.
 *
 * <p>Only completions matter here: they mark the calendar week as active, which is what constancy
 * measures. The availability counters are owned by the courses domain, so a retried completion can
 * never double count progress. An event this consumer cannot understand is thrown away after the
 * retries, into the dead letter topic, never silently dropped.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingChallengesListener {

    /** Consumer group of the wellbeing signals. */
    public static final String GROUP_ID = "tpi-notifications-bienestar-challenges";

    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Completion event this consumer reacts to. */
    private static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Payload field carrying the student of a completion. */
    private static final FieldAliases ID_USER =
            new FieldAliases("id_user", "idUser", "student_id", "studentId");

    /** Payload field carrying the challenge. */
    private static final FieldAliases CHALLENGE_ID =
            new FieldAliases("challenge_id", "challengeId");

    /** Payload field carrying the course, when the producer sends it. */
    private static final FieldAliases COURSE_ID =
            new FieldAliases("course_cohort_id", "course_id", "courseCohortId", "courseId",
                    "id_course", "idCourse");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingChallengesListener.class);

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
    public WellbeingChallengesListener(final ContractEventReader reader,
                                       final WellbeingSignalService signals,
                                       final WellbeingProcessedEventRepository processedEvents,
                                       final Clock serviceClock) {
        this.eventReader = reader;
        this.signalService = signals;
        this.processedEventRepository = processedEvents;
        this.clock = serviceClock;
    }

    /**
     * Consumes one challenge event.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.challenges-results}",
            groupId = "${app.kafka.consumer.bienestar.challenges-group:tpi-notifications-bienestar-challenges}")
    public void onChallengeEvent(final String payload, final Acknowledgment acknowledgment) {
        final ContractEnvelope envelope = read(payload);
        if (!CHALLENGE_COMPLETED.equals(envelope.eventType())) {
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
        final UUID studentId = envelope.payload().uuid(ID_USER);
        final String challengeId = envelope.payload().text(CHALLENGE_ID);
        if (studentId == null || challengeId == null) {
            throw new CorruptWellbeingEventException(
                    "CHALLENGE_COMPLETED is missing the student or the challenge");
        }
        final Instant occurredAt = envelope.timestamp() == null ? clock.instant() : envelope.timestamp();
        signalService.recordChallengeActivity(studentId, challengeId, occurredAt,
                envelope.payload().uuid(COURSE_ID));
        try {
            processedEventRepository.save(new WellbeingProcessedEvent(eventId, clock.instant()));
        } catch (DataIntegrityViolationException dup) {
            // concurrent delivery of the same event -- already processed
        }
        acknowledgment.acknowledge();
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
