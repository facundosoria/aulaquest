package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesMaxRefreshService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Projects course events into wellbeing: membership rows and effective parameter changes.
 *
 * <p>The daily roster job remains the safety net. This listener makes an enrollment visible without
 * waiting for that job, closes the rows when the student leaves or the cohort stops, and refreshes
 * the lives ceiling when a cohort overrides PAR-12.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCoursesListener {

    /** Consumer group of the wellbeing signals. */
    public static final String GROUP_ID = "tpi-notifications-bienestar-courses";

    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** A student joined. */
    private static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Names the courses domain uses when a student leaves. */
    private static final Set<String> STUDENT_LEFT = Set.of(
            "STUDENT_UNENROLLED", "STUDENT_DROPPED", "STUDENT_DISENROLLED");

    /** Names used when a cohort stops running. */
    private static final Set<String> COURSE_STOPPED = Set.of(
            "COURSE_COHORT_ARCHIVED", "COURSE_ARCHIVED",
            "COURSE_COHORT_DISABLED", "COURSE_DISABLED", "COURSE_COHORT_DEACTIVATED");

    /** Effective course parameters changed after a cohort override. */
    private static final String COURSE_PARAMETERS_CHANGED = "COURSE_PARAMETERS_CHANGED";

    /** Parameter key of the lives ceiling. */
    private static final String PARAM_MAX_LIVES = "PAR-12";

    /** Payload field carrying the changed parameter keys. */
    private static final FieldAliases CHANGED_KEYS =
            new FieldAliases("changed_keys", "changedKeys");

    /** Payload field carrying the cohort. */
    private static final FieldAliases COURSE_ID =
            new FieldAliases("course_cohort_id", "course_id", "courseCohortId", "courseId");

    /** Payload field carrying the student. */
    private static final FieldAliases STUDENT_ID =
            new FieldAliases("student_id", "studentId", "id_user", "idUser");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingCoursesListener.class);

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Idempotency store. */
    private final WellbeingProcessedEventRepository processedEventRepository;

    /** Lives ceiling refresh after a parameter override. */
    private final WellbeingLivesMaxRefreshService livesMaxRefreshService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param reader contract reader.
     * @param signals signal ingestion.
     * @param processedEvents idempotency store.
     * @param livesMaxRefresh lives ceiling refresh.
     * @param serviceClock clock.
     */
    public WellbeingCoursesListener(final ContractEventReader reader, final WellbeingSignalService signals,
                                    final WellbeingProcessedEventRepository processedEvents,
                                    final WellbeingLivesMaxRefreshService livesMaxRefresh,
                                    final Clock serviceClock) {
        this.eventReader = reader;
        this.signalService = signals;
        this.processedEventRepository = processedEvents;
        this.livesMaxRefreshService = livesMaxRefresh;
        this.clock = serviceClock;
    }

    /**
     * Consumes one courses event.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.courses-lifecycle}",
            groupId = "${app.kafka.consumer.bienestar.courses-group:tpi-notifications-bienestar-courses}")
    @Transactional
    public void onCourseEvent(final String payload, final Acknowledgment acknowledgment) {
        final ContractEnvelope envelope = read(payload);
        final String eventType = envelope.eventType();
        if (!isRelevant(eventType)) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Discarding {} with unsupported eventVersion {}", eventType, envelope.eventVersion());
            acknowledgment.acknowledge();
            return;
        }
        final UUID eventId = requireId(envelope);
        if (processedEventRepository.existsById(eventId)) {
            acknowledgment.acknowledge();
            return;
        }
        final Instant occurredAt = envelope.timestamp() == null ? clock.instant() : envelope.timestamp();
        final UUID courseId = envelope.payload().uuid(COURSE_ID);
        if (courseId == null) {
            throw new CorruptWellbeingEventException(eventType + " is missing the course");
        }
        if (COURSE_PARAMETERS_CHANGED.equals(eventType)) {
            handleParameters(envelope, courseId);
        } else if (COURSE_STOPPED.contains(eventType)) {
            signalService.deactivateCourse(courseId, occurredAt);
        } else {
            handleMembership(envelope, eventType, courseId, occurredAt);
        }
        processedEventRepository.save(new WellbeingProcessedEvent(eventId, clock.instant()));
        acknowledgment.acknowledge();
    }

    private static boolean isRelevant(final String eventType) {
        return STUDENT_ENROLLED.equals(eventType) || STUDENT_LEFT.contains(eventType)
                || COURSE_STOPPED.contains(eventType) || COURSE_PARAMETERS_CHANGED.equals(eventType);
    }

    private void handleParameters(final ContractEnvelope envelope, final UUID courseId) {
        if (par12Changed(envelope.payload())) {
            livesMaxRefreshService.refreshCourse(courseId,
                    EventOrganization.require(envelope.organizationId()));
        }
    }

    private void handleMembership(final ContractEnvelope envelope, final String eventType,
                                  final UUID courseId, final Instant occurredAt) {
        final UUID studentId = envelope.payload().uuid(STUDENT_ID);
        if (studentId == null) {
            throw new CorruptWellbeingEventException(eventType + " is missing the student");
        }
        if (STUDENT_ENROLLED.equals(eventType)) {
            signalService.enroll(studentId, courseId, occurredAt);
        } else {
            signalService.deactivate(studentId, courseId, occurredAt);
        }
    }

    private static boolean par12Changed(final ContractPayload payload) {
        final JsonNode changed = payload.node(CHANGED_KEYS);
        if (changed == null || !changed.isArray()) {
            return false;
        }
        for (final JsonNode key : changed) {
            if (PARAM_MAX_LIVES.equalsIgnoreCase(key.asText())) {
                return true;
            }
        }
        return false;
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
