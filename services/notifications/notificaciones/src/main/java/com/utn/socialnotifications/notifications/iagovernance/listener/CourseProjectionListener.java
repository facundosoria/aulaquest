package com.utn.socialnotifications.notifications.iagovernance.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceProcessedEvent;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Feeds the calendar half of the {@code course_ia_calibration} projection from the events the
 * courses domain publishes (G02 HU2/6).
 *
 * <p>The unit of this domain is the <b>cohort</b> ({@code course_cohort_id}), not the base course:
 * a cohort has its own dates and its own professor, and it is what the story calls "curso o
 * comisión". The projection keys on it.
 *
 * <p>Three events carry what the preventive scan needs, and each one carries only part of it:
 * <ul>
 *   <li>The DRAFT cohort event brings a cohort into the scan while it still can be alerted. Its
 *       name is configuration, not a constant, because the courses domain has not published this
 *       contract yet — see {@code docs/ia-governance-contratos-provisorios.md}.</li>
 *   <li>{@code COURSE_COHORT_ACTIVATED} brings the cohort's dates, but not its professor.</li>
 *   <li>{@code PROFESSOR_ASSIGNED} brings the professor, but not the dates.</li>
 * </ul>
 * So each one refreshes only its own part and never erases what the others reported.
 *
 * <p>A cohort that arrives already inside the preventive window is evaluated on the spot instead of
 * waiting for the next daily sweep, and so is one whose titular arrives later: until the titular is
 * known there is nobody to alert but the admins.
 *
 * <p>This listener runs under its own consumer group, separate from the notification pipeline that
 * also consumes {@code courses.events}. Kafka delivers a copy per group, so projecting a cohort
 * neither depends on nor interferes with deciding whether that event produces a notification.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class CourseProjectionListener {

    /**
     * Consumer group of the projection, independent from the notification pipeline and named after
     * the team, as the platform event contract requires.
     */
    public static final String PROJECTION_GROUP_ID = "tema-11-ia-governance-projection-group";

    /** Only version 1 of the envelope contract is supported, per the platform contract. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseProjectionListener.class);

    /** Canonical event type of a cohort that becomes active. */
    private static final String COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Canonical event type of a professor assigned to a cohort. */
    private static final String PROFESSOR_ASSIGNED = "PROFESSOR_ASSIGNED";

    /** Payload field carrying the cohort identifier. */
    private static final String COHORT_ID_FIELD = "course_cohort_id";

    /** Payload field carrying the cohort start date (ISO YYYY-MM-DD). */
    private static final String START_DATE_FIELD = "start_date";

    /** Payload field carrying the assigned professor. */
    private static final String PROFESSOR_ID_FIELD = "professor_id";

    /** Payload field carrying the kind of assignment. */
    private static final String ROLE_FIELD = "role";

    /** Assignment role that identifies the docente titular of the cohort. */
    private static final String TITULAR_ROLE = "PROFESSOR";

    /** Projection updates. */
    private final CourseCalibrationProjectionService projectionService;

    /** Preventive evaluation of a cohort whose data just arrived. */
    private final PreventiveCalibrationScanner preventiveScanner;

    /** Name of the still-unpublished DRAFT cohort event. */
    private final IaGovernanceProperties governanceProperties;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Idempotency store. */
    private final IaGovernanceProcessedEventRepository processedEventRepository;

    /**
     * Creates the listener with idempotency repository.
     *
     * @param projections projection updates.
     * @param scanner preventive evaluation of a refreshed cohort.
     * @param governance configured name of the DRAFT cohort event.
     * @param mapper JSON mapper.
     * @param processedEvents idempotency repository.
     */
    @Autowired
    public CourseProjectionListener(final CourseCalibrationProjectionService projections,
                                    final PreventiveCalibrationScanner scanner,
                                    final IaGovernanceProperties governance,
                                    final ObjectMapper mapper,
                                    final IaGovernanceProcessedEventRepository processedEvents) {
        this.projectionService = projections;
        this.preventiveScanner = scanner;
        this.governanceProperties = governance;
        this.objectMapper = mapper;
        this.processedEventRepository = processedEvents;
    }

    /**
     * Creates the listener for callers that do not supply an idempotency repository.
     *
     * @param projections projection updates.
     * @param scanner preventive evaluation of a refreshed cohort.
     * @param governance configured name of the DRAFT cohort event.
     * @param mapper JSON mapper.
     */
    public CourseProjectionListener(final CourseCalibrationProjectionService projections,
                                    final PreventiveCalibrationScanner scanner,
                                    final IaGovernanceProperties governance,
                                    final ObjectMapper mapper) {
        this(projections, scanner, governance, mapper, null);
    }

    /**
     * Consumes a courses-domain event and refreshes the projection.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ack.
     */
    // The rethrow is deliberate: the generic catch below skips bad events, but one without organization
    // must reach the Kafka error handler so it lands in the dead-letter topic.
    @SuppressWarnings("PMD.AvoidRethrowingException")
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.courses-lifecycle}", groupId = PROJECTION_GROUP_ID)
    public void onCourseEvent(final String payload, final Acknowledgment acknowledgment) {
        try {
            project(payload);
        } catch (MissingEventOrganizationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            LOGGER.warn("Skipping course event that could not be projected", exception);
        }
        acknowledgment.acknowledge();
    }

    /**
     * Projects one event, when it carries data the projection needs.
     *
     * @param payload JSON EventEnvelope.
     */
    private void project(final String payload) {
        final EventEnvelope<?> envelope = readEnvelope(payload);
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Rejecting course event '{}' with unsupported eventVersion {}; expected {}",
                    envelope.eventType(), envelope.eventVersion(), SUPPORTED_EVENT_VERSION);
            return;
        }
        if (envelope.eventId() != null && processedEventRepository != null
                && processedEventRepository.existsById(envelope.eventId())) {
            LOGGER.debug("Skipping already processed course projection event {}", envelope.eventId());
            return;
        }
        if (!(envelope.payload() instanceof Map<?, ?> payloadMap)) {
            return;
        }
        final UUID cohortId = uuidField(payloadMap, COHORT_ID_FIELD);
        if (cohortId == null) {
            return;
        }
        final UUID organizationId = EventOrganization.require(envelope.organizationId());
        final Instant consumedAt = envelope.timestamp() == null ? Instant.now() : envelope.timestamp();
        if (governanceProperties.draftCohortEvent().equals(envelope.eventType())) {
            projectDraftCohort(payloadMap, organizationId, cohortId, consumedAt);
        } else if (COHORT_ACTIVATED.equals(envelope.eventType())) {
            projectionService.projectCohortCalendar(organizationId, cohortId, ProjectedCourseStatus.ACTIVE,
                    startDate(payloadMap), consumedAt);
        } else if (PROFESSOR_ASSIGNED.equals(envelope.eventType())) {
            projectTitular(payloadMap, organizationId, cohortId, consumedAt);
        }
        if (envelope.eventId() != null && processedEventRepository != null) {
            processedEventRepository.save(new IaGovernanceProcessedEvent(envelope.eventId(), consumedAt));
        }
    }

    /**
     * Brings a cohort that is still in DRAFT into the preventive scan and evaluates it at once.
     *
     * <p>When the event also names the responsible professor it is recorded, so a cohort created
     * close to its start date can alert its docente on the first event instead of waiting for the
     * assignment to arrive separately.
     *
     * @param payloadMap event payload.
     * @param organizationId organization the event belongs to.
     * @param cohortId affected cohort.
     * @param consumedAt moment the event was consumed.
     */
    private void projectDraftCohort(final Map<?, ?> payloadMap, final UUID organizationId, final UUID cohortId,
                                    final Instant consumedAt) {
        CourseIaCalibration projected = projectionService.projectCohortCalendar(organizationId, cohortId,
                ProjectedCourseStatus.DRAFT, startDate(payloadMap), consumedAt);
        final UUID professorId = uuidField(payloadMap, PROFESSOR_ID_FIELD);
        if (professorId != null) {
            projected = projectionService.assignTitular(organizationId, cohortId, professorId, consumedAt);
        }
        preventiveScanner.evaluate(projected, consumedAt);
    }

    /**
     * Records the titular docente, ignoring assignments of any other kind.
     *
     * <p>The courses domain assigns GESTOR, PROFESSOR and PROFESSOR_READ_ONLY through the same
     * event; only the PROFESSOR is the titular the story alerts.
     *
     * @param payloadMap event payload.
     * @param organizationId organization the event belongs to.
     * @param cohortId affected cohort.
     * @param consumedAt moment the event was consumed.
     */
    private void projectTitular(final Map<?, ?> payloadMap, final UUID organizationId, final UUID cohortId,
                                final Instant consumedAt) {
        final Object role = payloadMap.get(ROLE_FIELD);
        if (role == null || !TITULAR_ROLE.equals(role.toString().trim().toUpperCase(Locale.ROOT))) {
            return;
        }
        final UUID professorId = uuidField(payloadMap, PROFESSOR_ID_FIELD);
        if (professorId == null) {
            LOGGER.warn("Assignment on cohort {} carries no valid '{}'", cohortId, PROFESSOR_ID_FIELD);
            return;
        }
        preventiveScanner.evaluate(
                projectionService.assignTitular(organizationId, cohortId, professorId, consumedAt), consumedAt);
    }

    /**
     * Reads the cohort start date.
     *
     * <p>The courses contract publishes it as a plain date ({@code YYYY-MM-DD}), not as an instant,
     * so it is anchored at the start of that day in UTC — the same zone the scan reasons in.
     *
     * @param payloadMap event payload.
     * @return the start instant, or null when absent or malformed.
     */
    private static Instant startDate(final Map<?, ?> payloadMap) {
        final Object value = payloadMap.get(START_DATE_FIELD);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.toString()).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException exception) {
            LOGGER.warn("Field '{}' is not a valid ISO date: {}", START_DATE_FIELD, value);
            return null;
        }
    }

    /**
     * Reads a UUID field from the payload, tolerating absent or malformed values.
     *
     * @param payloadMap event payload.
     * @param field field name.
     * @return the value, or null when absent or invalid.
     */
    private static UUID uuidField(final Map<?, ?> payloadMap, final String field) {
        final Object value = payloadMap.get(field);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Field '{}' is not a valid UUID: {}", field, value);
            return null;
        }
    }

    /**
     * Parses the event envelope.
     *
     * @param payload JSON EventEnvelope.
     * @return the envelope.
     */
    private EventEnvelope<?> readEnvelope(final String payload) {
        try {
            return objectMapper.readValue(payload, EventEnvelope.class);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Malformed course event payload", exception);
        }
    }
}
