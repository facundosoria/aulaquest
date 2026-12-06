package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.AdministrationEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.GlobalConfigurationChangedPayload;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.ParameterDefinitionCreatedPayload;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Applies Backoffice parameter invalidations to the organization-scoped cache. */
@Component
@SuppressWarnings("PMD.CommentRequired")
public class GlobalConfigurationChangedConsumer {

    public static final String GROUP_ID = "tema-02-course-parameters-group";

    private final KafkaEventWire wire;
    private final BackofficeParameterCache cache;

    /** Applies cache changes once with their persistent state updates. */
    private final KafkaInboxExecutor inbox;

    public GlobalConfigurationChangedConsumer(KafkaEventWire wire, BackofficeParameterCache cache,
                                              KafkaInboxExecutor inboxExecutor) {
        this.wire = wire;
        this.cache = cache;
        this.inbox = inboxExecutor;
    }

    /** Ignores unrelated events and SYSTEM parameters. */
    @KafkaListener(topics = "${app.kafka.administration-events-topic:administration.events}",
            groupId = "${app.kafka.course-parameters-group:" + GROUP_ID + "}")
    public void consume(String message) {
        EventEnvelope<JsonNode> event = deserializeEnvelope(message);
        if (event == null) {
            return;
        }
        if (AdministrationEventTypes.GLOBAL_CONFIGURATION_CHANGED.equals(event.eventType())) {
            handleGlobalConfigurationChanged(event);
        } else if (AdministrationEventTypes.PARAMETER_DEFINITION_CREATED.equals(event.eventType())) {
            handleParameterDefinitionCreated(event);
        }
    }

    private void handleGlobalConfigurationChanged(EventEnvelope<JsonNode> event) {
        if (event.eventVersion() != AdministrationEventTypes.GLOBAL_CONFIGURATION_CHANGED_VERSION) {
            throw new IllegalArgumentException("Unsupported global configuration event version: "
                    + event.eventVersion());
        }
        GlobalConfigurationChangedPayload payload = deserializePayload(event.payload(),
                GlobalConfigurationChangedPayload.class);
        inbox.execute(event.eventId(), "global-configuration-changed", event.eventType(), () -> {
            if (payload.parameterType() == null || "COURSE".equalsIgnoreCase(payload.parameterType())) {
                cache.applyGlobalConfigurationChanged(event.organizationId(), payload.paramKey(),
                        payload.parameterType(), payload.value(), payload.version());
            }
        });
    }

    private void handleParameterDefinitionCreated(EventEnvelope<JsonNode> event) {
        if (event.eventVersion() != AdministrationEventTypes.PARAMETER_DEFINITION_CREATED_VERSION) {
            throw new IllegalArgumentException("Unsupported parameter definition created event version: "
                    + event.eventVersion());
        }
        ParameterDefinitionCreatedPayload payload = deserializePayload(event.payload(),
                ParameterDefinitionCreatedPayload.class);
        inbox.execute(event.eventId(), "parameter-definition-created", event.eventType(), () -> {
            if (payload.parameterType() == null || "COURSE".equalsIgnoreCase(payload.parameterType())) {
                cache.invalidateCourseDefaults(event.organizationId());
            }
        });
    }

    private EventEnvelope<JsonNode> deserializeEnvelope(String message) {
        try {
            return wire.readEnvelope(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid global configuration event", exception);
        }
    }

    private <T> T deserializePayload(JsonNode payload, Class<T> targetClass) {
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("Global configuration event payload is required");
        }
        try {
            return wire.readPayload(payload, targetClass);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid global configuration event payload", exception);
        }
    }
}
