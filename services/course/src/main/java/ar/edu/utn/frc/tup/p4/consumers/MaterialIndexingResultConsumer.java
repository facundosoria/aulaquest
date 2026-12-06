package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.MaterialIndexed;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventPayloads.MaterialIndexingFailed;
import ar.edu.utn.frc.tup.p4.events.LlmEvaluationEventTypes;
import ar.edu.utn.frc.tup.p4.services.content.MaterialIndexingService;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Consumes what llm-service answers about a published material. It reads the
 * same topic as the calibration results, in its own consumer group, so each
 * listener receives every message and ignores the types it does not handle.
 */
@Component
public class MaterialIndexingResultConsumer {

    /** Reader of the platform wire format (snake_case, unknown fields ignored). */
    private final KafkaEventWire wire;

    /** Stores the answer next to the file. */
    private final MaterialIndexingService indexing;

    /** Runs the material effect once with its Inbox record. */
    private final KafkaInboxExecutor inbox;

    /**
     * @param eventWire reader of the platform wire format
     * @param indexingService stores the answer next to the file
     * @param inboxExecutor transactional Kafka Inbox executor
     */
    public MaterialIndexingResultConsumer(KafkaEventWire eventWire, MaterialIndexingService indexingService,
                                          KafkaInboxExecutor inboxExecutor) {
        this.wire = eventWire;
        this.indexing = indexingService;
        this.inbox = inboxExecutor;
    }

    /**
     * Consumes a result event; other event types of the topic are ignored.
     *
     * @param message serialized event envelope
     */
    @KafkaListener(topics = "${app.kafka.calibration-events-topic:llm.events}",
            groupId = "${app.kafka.consumer-group:tema-02-course-group}-material")
    public void consume(String message) {
        EventEnvelope<JsonNode> event = readEnvelope(message);
        String type = event.eventType();
        boolean indexed = LlmEvaluationEventTypes.MATERIAL_INDEXED.equals(type);
        if (!indexed && !LlmEvaluationEventTypes.MATERIAL_INDEXING_FAILED.equals(type)) {
            return;
        }
        if (event.eventVersion() != LlmEvaluationEventTypes.MATERIAL_EVENT_VERSION) {
            throw new IllegalArgumentException("Unsupported material event version: " + event.eventVersion());
        }
        if (indexed) {
            MaterialIndexed payload = readPayload(event.payload(), MaterialIndexed.class);
            UUID materialId = requireId(payload.materialId());
            inbox.execute(event.eventId(), "material-indexing-result", event.eventType(),
                    () -> OrganizationScope.withEventOrganization(event.organizationId(),
                            () -> indexing.indexed(materialId, payload.version())));
        } else {
            MaterialIndexingFailed payload = readPayload(event.payload(), MaterialIndexingFailed.class);
            UUID materialId = requireId(payload.materialId());
            inbox.execute(event.eventId(), "material-indexing-result", event.eventType(),
                    () -> OrganizationScope.withEventOrganization(event.organizationId(),
                            () -> indexing.failed(materialId, payload.version(), payload.failureReason(),
                                    payload.subReason(), payload.humanHint())));
        }
    }

    private EventEnvelope<JsonNode> readEnvelope(String message) {
        try {
            EventEnvelope<JsonNode> event = wire.readEnvelope(message);
            if (event == null) {
                throw new IllegalArgumentException("Material event envelope is required");
            }
            return event;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid material event", exception);
        }
    }

    private <T> T readPayload(JsonNode payload, Class<T> type) {
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("Material event payload is required");
        }
        try {
            return wire.readPayload(payload, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid material event payload", exception);
        }
    }

    private static UUID requireId(UUID materialId) {
        if (materialId == null) {
            throw new IllegalArgumentException("Material event requires material_id");
        }
        return materialId;
    }
}
