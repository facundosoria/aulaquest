package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes Accounting's lives movements with the wellbeing consumer group.
 *
 * <p>Accounting owns the balance: both events carry the resulting {@code current_lives}, so the
 * service never has to reconstruct the account from deltas. A missing balance is a corrupt event,
 * never zero. The maximum is the effective PAR-12 of the course, resolved by Courses.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingAccountingListener {

    /** Consumer group of the wellbeing signals. */
    public static final String GROUP_ID = "tpi-notifications-bienestar-accounting";

    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Life credited event. */
    private static final String LIFE_CREDITED = "LIFE_CREDITED";

    /** Life debited event. */
    private static final String LIFE_DEBITED = "LIFE_DEBITED";

    /** Life movement reversed event (compensatory lives adjustment). */
    private static final String LIFE_MOVEMENT_REVERSED = "LIFE_MOVEMENT_REVERSED";

    /** Payload field carrying the student. */
    private static final FieldAliases STUDENT_ID =
            new FieldAliases("student_id", "studentId");

    /** Payload field carrying the course cohort. */
    private static final FieldAliases COURSE_ID =
            new FieldAliases("course_id", "course_cohort_id", "courseId", "courseCohortId");

    /** Payload field carrying the balance after the movement. */
    private static final FieldAliases CURRENT_LIVES =
            new FieldAliases("current_lives", "currentLives");

    /** Payload field carrying the never-lost flag. */
    private static final FieldAliases NEVER_LOST =
            new FieldAliases("never_lost_a_life", "neverLostALife", "never_lost_life", "neverLostLife");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingAccountingListener.class);

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Idempotency store. */
    private final WellbeingProcessedEventRepository processedEventRepository;

    /** Effective lives ceiling per course. */
    private final WellbeingLivesLimitService livesLimitService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param reader contract reader.
     * @param signals signal ingestion.
     * @param processedEvents idempotency store.
     * @param livesLimit course lives ceiling cache.
     * @param serviceClock clock.
     */
    public WellbeingAccountingListener(final ContractEventReader reader,
                                       final WellbeingSignalService signals,
                                       final WellbeingProcessedEventRepository processedEvents,
                                       final WellbeingLivesLimitService livesLimit,
                                       final Clock serviceClock) {
        this.eventReader = reader;
        this.signalService = signals;
        this.processedEventRepository = processedEvents;
        this.livesLimitService = livesLimit;
        this.clock = serviceClock;
    }

    /**
     * Consumes one Accounting event.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @KafkaListener(topics = "${app.kafka.topics.accounting-events:accounting.events}",
            groupId = "${app.kafka.consumer.bienestar.accounting-group:tpi-notifications-bienestar-accounting}")
    public void onAccountingEvent(final String payload, final Acknowledgment acknowledgment) {
        final ContractEnvelope envelope = read(payload);
        if (!isLivesEvent(envelope.eventType())) {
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
        final int currentLives = requiredInt(body);
        final Boolean neverLost = neverLost(body);
        final Optional<Integer> maxLives = livesLimitService.maxLives(courseId,
                EventOrganization.require(envelope.organizationId()));
        final Instant occurredAt = envelope.timestamp() == null ? clock.instant() : envelope.timestamp();
        signalService.recordLivesSignal(studentId, courseId, currentLives, maxLives.orElse(null),
                neverLost, occurredAt);
        processedEventRepository.save(new WellbeingProcessedEvent(eventId, clock.instant()));
        acknowledgment.acknowledge();
    }

    private static boolean isLivesEvent(final String eventType) {
        return LIFE_CREDITED.equals(eventType)
                || LIFE_DEBITED.equals(eventType)
                || LIFE_MOVEMENT_REVERSED.equals(eventType);
    }

    private static int requiredInt(final ContractPayload body) {
        final JsonNode value = body.node(CURRENT_LIVES);
        if (value == null || value.isNull() || !value.canConvertToInt()) {
            throw new CorruptWellbeingEventException("the life event is missing current_lives");
        }
        return value.intValue();
    }

    private static Boolean neverLost(final ContractPayload body) {
        final JsonNode value = body.node(NEVER_LOST);
        return value == null || value.isNull() ? null : value.asBoolean();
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
