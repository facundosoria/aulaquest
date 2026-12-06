package com.utn.socialnotifications.notifications.iagovernance.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.DeviationMeasurement;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceProcessedEvent;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.DeviationAlertProcessor;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.LinkedHashMap;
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
 * Consumes calibration incidents from the LLM domain and raises the deviation alert (G02 HU2/6,
 * RF-IA-32).
 *
 * <p>Listens on {@code llm.events}, which the platform contract names as the canonical topic of the
 * AI evaluation domain, discriminating by {@code eventType}. Note that the alias
 * {@code system.moderation.events} that another consumer of this service still uses is marked in the
 * contract as a transitional bridge towards this topic.
 *
 * <p><b>Assumed contract, pending confirmation from Tema 07.</b> The catalogue names
 * {@code CALIBRATION_SUSPENDED} but does not document its fields, so the field names live in the
 * constants below and nowhere else: aligning them later is a one-line change per field. The event
 * type itself is not even a constant but configuration ({@code app.ia-governance.deviation-event}),
 * so whatever the LLM domain ends up publishing costs a property and no rebuild. Nothing persists
 * the foreign name either: the stored alert carries this service's own event type and the source
 * event id, so a rename migrates no data.
 *
 * <p><b>Why the default is not EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE.</b> The notification
 * pipeline of this same service already routes that type on this very topic, under a different
 * consumer group and straight to an approved template. Kafka delivers one copy per group, so naming
 * it here as well would put two bells in front of the docente for a single incident. Which of the
 * two paths owns this alert is a decision for the team, not a default to slip in: the pipeline has
 * the editable template but applies no threshold, while this path evaluates both halves of PAR-14,
 * writes the audit row and feeds the governance console.
 *
 * <p>Redelivery is safe. Kafka delivers at least once, so the alert carries the event id and a
 * replay of the same incident raises nothing.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class CalibrationDeviationListener {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CalibrationDeviationListener.class);

    /** Only version 1 of the envelope contract is supported, per the platform contract. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Payload field carrying the affected course. ASSUMED — to confirm with Tema 07. */
    private static final String COURSE_ID_FIELD = "course_id";

    /** Payload field carrying the measured deviation. ASSUMED — to confirm with Tema 07. */
    private static final String DEVIATION_FIELD = "deviation_metric";

    /**
     * Payload field carrying the deviation of each evaluated dimension. ASSUMED — to confirm with
     * Tema 07. Without it only the first half of PAR-14 can be checked, since the per-dimension cap
     * needs the per-dimension numbers.
     */
    private static final String DIMENSIONS_FIELD = "dimension_deviations";

    /** Name of the event that reports a calibration run, provisional and read from configuration. */
    private final IaGovernanceProperties governanceProperties;

    /** Projection updates. */
    private final CourseCalibrationProjectionService projectionService;

    /** Threshold evaluation and alerting. */
    private final DeviationAlertProcessor deviationProcessor;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Idempotency store. */
    private final IaGovernanceProcessedEventRepository processedEventRepository;

    /**
     * Creates the listener with idempotency repository.
     *
     * @param projections projection updates.
     * @param governance configured name of the deviation event.
     * @param deviations threshold evaluation and alerting.
     * @param mapper JSON mapper.
     * @param processedEvents idempotency repository.
     */
    @Autowired
    public CalibrationDeviationListener(final CourseCalibrationProjectionService projections,
                                        final IaGovernanceProperties governance,
                                        final DeviationAlertProcessor deviations,
                                        final ObjectMapper mapper,
                                        final IaGovernanceProcessedEventRepository processedEvents) {
        this.projectionService = projections;
        this.governanceProperties = governance;
        this.deviationProcessor = deviations;
        this.objectMapper = mapper;
        this.processedEventRepository = processedEvents;
    }

    /**
     * Creates the listener for callers that do not supply an idempotency repository.
     *
     * @param projections projection updates.
     * @param governance configured name of the deviation event.
     * @param deviations threshold evaluation and alerting.
     * @param mapper JSON mapper.
     */
    public CalibrationDeviationListener(final CourseCalibrationProjectionService projections,
                                        final IaGovernanceProperties governance,
                                        final DeviationAlertProcessor deviations,
                                        final ObjectMapper mapper) {
        this(projections, governance, deviations, mapper, null);
    }

    /**
     * Consumes a calibration incident and raises the alert when the deviation exceeds tolerance.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ack.
     */
    // The rethrow is deliberate: the generic catch below skips bad events, but one without organization
    // must reach the Kafka error handler so it lands in the dead-letter topic.
    @SuppressWarnings("PMD.AvoidRethrowingException")
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.llm-events}",
            groupId = CourseProjectionListener.PROJECTION_GROUP_ID)
    public void onCalibrationEvent(final String payload, final Acknowledgment acknowledgment) {
        try {
            handle(payload);
        } catch (MissingEventOrganizationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            LOGGER.warn("Skipping calibration event that could not be processed", exception);
        }
        acknowledgment.acknowledge();
    }

    /**
     * Processes one event, when it reports a calibration incident.
     *
     * @param payload JSON EventEnvelope.
     */
    private void handle(final String payload) {
        final EventEnvelope<?> envelope = readEnvelope(payload);
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Rejecting calibration event '{}' with unsupported eventVersion {}; expected {}",
                    envelope.eventType(), envelope.eventVersion(), SUPPORTED_EVENT_VERSION);
            return;
        }
        if (envelope.eventId() != null && processedEventRepository != null
                && processedEventRepository.existsById(envelope.eventId())) {
            LOGGER.debug("Skipping already processed calibration event {}", envelope.eventId());
            return;
        }
        if (!governanceProperties.deviationEvent().equals(envelope.eventType())) {
            return;
        }
        if (!(envelope.payload() instanceof Map<?, ?> payloadMap)) {
            LOGGER.warn("Calibration event {} carries no object payload; nothing to process",
                    envelope.eventType());
            return;
        }
        final UUID courseId = courseId(payloadMap);
        final Double deviation = deviation(payloadMap);
        if (courseId == null || deviation == null) {
            LOGGER.warn("Calibration event {} lacks a valid '{}' or '{}'; nothing to process",
                    envelope.eventType(), COURSE_ID_FIELD, DEVIATION_FIELD);
            return;
        }
        final UUID organizationId = EventOrganization.require(envelope.organizationId());
        final Instant reportedAt = envelope.timestamp() == null ? Instant.now() : envelope.timestamp();
        final CourseIaCalibration refreshed =
                projectionService.recordRecalibrationResult(organizationId, courseId, deviation, reportedAt);
        deviationProcessor.process(refreshed, new DeviationMeasurement(deviation, dimensions(payloadMap)),
                reportedAt, envelope.eventId());
        if (envelope.eventId() != null && processedEventRepository != null) {
            processedEventRepository.save(new IaGovernanceProcessedEvent(envelope.eventId(), reportedAt));
        }
    }

    /**
     * Reads the per-dimension deviations from the payload.
     *
     * <p>Values keep the sign the evaluator measured, because PAR-14 caps them at ±10 points and a
     * dimension scoring below the human reference breaks the cap just as one scoring above. A
     * dimension reported without a number is dropped rather than guessed at.
     *
     * @param payloadMap event payload.
     * @return the measured dimensions, empty when the event reports only the average.
     */
    private static Map<String, Double> dimensions(final Map<?, ?> payloadMap) {
        if (!(payloadMap.get(DIMENSIONS_FIELD) instanceof Map<?, ?> reported)) {
            return Map.of();
        }
        final Map<String, Double> measured = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> dimension : reported.entrySet()) {
            if (dimension.getKey() != null && dimension.getValue() instanceof Number number) {
                measured.put(dimension.getKey().toString(), number.doubleValue());
            } else {
                LOGGER.warn("Dropping dimension '{}' reported without a numeric deviation",
                        dimension.getKey());
            }
        }
        return measured;
    }

    /**
     * Reads the affected course from the payload.
     *
     * @param payloadMap event payload.
     * @return the course, or null when absent or malformed.
     */
    private static UUID courseId(final Map<?, ?> payloadMap) {
        final Object value = payloadMap.get(COURSE_ID_FIELD);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Field '{}' is not a valid UUID: {}", COURSE_ID_FIELD, value);
            return null;
        }
    }

    /**
     * Reads the measured deviation from the payload.
     *
     * <p>A negative value is refused rather than stored: the projection and the database both reject
     * it, and failing here keeps the reason in the log next to the offending event.
     *
     * @param payloadMap event payload.
     * @return the deviation, or null when absent or malformed.
     */
    private static Double deviation(final Map<?, ?> payloadMap) {
        final Object value = payloadMap.get(DEVIATION_FIELD);
        if (!(value instanceof Number number)) {
            return null;
        }
        final double deviation = number.doubleValue();
        if (deviation < 0) {
            LOGGER.warn("Field '{}' is negative: {}", DEVIATION_FIELD, deviation);
            return null;
        }
        return deviation;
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
            throw new IllegalArgumentException("Malformed calibration event payload", exception);
        }
    }
}
