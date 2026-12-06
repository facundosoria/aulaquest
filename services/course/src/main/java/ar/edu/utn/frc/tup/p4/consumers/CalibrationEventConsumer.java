package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.CalibrationActivated;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.CalibrationRunFailed;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.CalibrationRunResult;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.CalibrationSuspended;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventTypes;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationProjectionService;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes the calibration lifecycle published by LLM Evaluation. Only an
 * activated calibration changes the cohort status; suspended brings it back to
 * PENDING and the run results are informative. Unknown types are ignored
 * because the topic carries other LLM events.
 */
@Component
public class CalibrationEventConsumer {

    /** Records events that are informative or out of order. */
    private static final Logger LOG = LoggerFactory.getLogger(CalibrationEventConsumer.class);

    /** Scope of the calibration events that belong to a whole cohort. */
    private static final String COURSE_SCOPE = "COURSE";

    /** Reader of the platform wire format (snake_case, unknown fields ignored). */
    private final KafkaEventWire wire;

    /** Applies the calibration truth onto the cohort. */
    private final CalibrationProjectionService projection;

    /** Executes the projection once together with its Inbox record. */
    private final KafkaInboxExecutor inbox;

    /**
     * Creates the calibration event consumer.
     *
     * @param eventWire reader of the platform wire format
     * @param calibrationProjection projection of the calibration status
     * @param inboxExecutor transactional Kafka Inbox executor
     */
    public CalibrationEventConsumer(KafkaEventWire eventWire,
                                    CalibrationProjectionService calibrationProjection,
                                    KafkaInboxExecutor inboxExecutor) {
        this.wire = eventWire;
        this.projection = calibrationProjection;
        this.inbox = inboxExecutor;
    }

    /**
     * Consumes a calibration event and projects its result.
     *
     * @param message serialized event envelope
     */
    @KafkaListener(topics = "${app.kafka.calibration-events-topic:llm.events}",
            groupId = "${app.kafka.consumer-group:tema-02-course-group}-calibration",
            properties = {"auto.offset.reset=latest"})
    public void consume(String message) {
        EventEnvelope<JsonNode> event = deserialize(message);
        String type = event.eventType();
        if (!isKnown(type)) {
            return;
        }
        validateVersion(event);
        UUID organizationId = event.organizationId();
        inbox.execute(event.eventId(), "calibration-events", type,
                () -> OrganizationScope.withEventOrganization(organizationId, () -> {
                    switch (type) {
                        case LlmEvaluationEventTypes.CALIBRATION_ACTIVATED -> activated(event);
                        case LlmEvaluationEventTypes.CALIBRATION_SUSPENDED -> suspended(event);
                        case LlmEvaluationEventTypes.CALIBRATION_APPROVED,
                                LlmEvaluationEventTypes.CALIBRATION_OUT_OF_TOLERANCE -> logResult(event);
                        case LlmEvaluationEventTypes.CALIBRATION_RUN_FAILED -> logFailure(event);
                        default -> LOG.warn("Unhandled calibration event type {}", type);
                    }
                }));
    }

    private void activated(EventEnvelope<JsonNode> event) {
        CalibrationActivated payload = deserializePayload(event.payload(), CalibrationActivated.class);
        if (payload.courseId() == null || payload.activationId() == null
                || payload.occurredAt() == null) {
            throw new IllegalArgumentException(
                    "Activated calibration requires course_id, activation_id and occurred_at");
        }
        if (!COURSE_SCOPE.equals(payload.scope())) {
            LOG.info("Ignoring {} activation for scope {}", payload.activationId(), payload.scope());
            return;
        }
        projection.activated(event.eventId(), payload.courseId(),
                payload.activationId(), payload.occurredAt());
    }

    private void suspended(EventEnvelope<JsonNode> event) {
        CalibrationSuspended payload = deserializePayload(event.payload(), CalibrationSuspended.class);
        if (payload.courseId() == null || payload.activationId() == null
                || payload.occurredAt() == null) {
            throw new IllegalArgumentException(
                    "Suspended calibration requires course_id, activation_id and occurred_at");
        }
        if (!COURSE_SCOPE.equals(payload.scope())) {
            LOG.info("Ignoring {} suspension for scope {}", payload.activationId(), payload.scope());
            return;
        }
        projection.suspended(event.eventId(), payload.courseId(),
                payload.activationId(), payload.occurredAt());
    }

    private void logResult(EventEnvelope<JsonNode> event) {
        CalibrationRunResult payload = deserializePayload(event.payload(), CalibrationRunResult.class);
        LOG.info("Calibration run {} for cohort {} finished as {}",
                payload.calibrationRunId(), payload.courseId(), event.eventType());
    }

    private void logFailure(EventEnvelope<JsonNode> event) {
        CalibrationRunFailed payload = deserializePayload(event.payload(), CalibrationRunFailed.class);
        LOG.warn("Calibration run {} for cohort {} failed: {}",
                payload.calibrationRunId(), payload.courseId(), payload.reason());
    }

    private EventEnvelope<JsonNode> deserialize(String message) {
        try {
            EventEnvelope<JsonNode> event = wire.readEnvelope(message);
            if (event == null) {
                throw new IllegalArgumentException("Calibration event envelope is required");
            }
            return event;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid calibration event payload", exception);
        }
    }

    private <T> T deserializePayload(JsonNode payload, Class<T> type) {
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("Calibration event payload is required");
        }
        try {
            return wire.readPayload(payload, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid calibration event payload", exception);
        }
    }

    private boolean isKnown(String type) {
        return LlmEvaluationEventTypes.CALIBRATION_ACTIVATED.equals(type)
                || LlmEvaluationEventTypes.CALIBRATION_SUSPENDED.equals(type)
                || LlmEvaluationEventTypes.CALIBRATION_APPROVED.equals(type)
                || LlmEvaluationEventTypes.CALIBRATION_OUT_OF_TOLERANCE.equals(type)
                || LlmEvaluationEventTypes.CALIBRATION_RUN_FAILED.equals(type);
    }

    private void validateVersion(EventEnvelope<JsonNode> event) {
        if (event.eventVersion() != LlmEvaluationEventTypes.CALIBRATION_EVENT_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported calibration event version: " + event.eventVersion());
        }
    }
}
