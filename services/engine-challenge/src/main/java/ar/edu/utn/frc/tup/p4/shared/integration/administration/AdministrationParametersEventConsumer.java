package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Updates dynamic system parameters when Backoffice announces a change. */
@Component
@ConditionalOnProperty(name = "app.administration.events-enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class AdministrationParametersEventConsumer {

    /** Backoffice parameter-change event type. */
    static final String EVENT_TYPE = "GLOBAL_CONFIGURATION_CHANGED";
    /** Backoffice dynamic parameter definition creation event type. */
    static final String DEFINITION_CREATED_EVENT_TYPE = "PARAMETER_DEFINITION_CREATED";
    /** Backoffice identity allowed to update the local dynamic parameter cache. */
    static final String BACKOFFICE_PRODUCER = "tema-12-backoffice-service";

    /** Bounded duplicate tracking; a redelivered event only costs one extra refresh. */
    private static final int MAX_TRACKED_EVENTS = 10000;

    /** Invalid-message diagnostics. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AdministrationParametersEventConsumer.class);

    /** Envelope parser. */
    private final ObjectMapper objectMapper;
    /** Dynamic parameter cache updated from Backoffice events. */
    private final ParameterCache parameterCache;
    /** Recently processed events. */
    private final Set<String> processedEventIds = new LinkedHashSet<>();

    /**
     * Creates the consumer for the dynamic parameter cache.
     *
     * @param mapper JSON envelope parser
     * @param cache dynamic parameter cache
     */
    @Autowired
    public AdministrationParametersEventConsumer(
            ObjectMapper mapper,
            ParameterCache cache) {
        this.objectMapper = mapper;
        this.parameterCache = cache;
    }

    /**
     * Creates the consumer with an internal dynamic parameter cache.
     *
     * @param mapper JSON envelope parser
     */
    public AdministrationParametersEventConsumer(
            ObjectMapper mapper) {
        this(mapper, new ParameterCache());
    }

    /**
     * Processes one platform envelope from {@code administration.events}.
     * @param serializedEvent JSON envelope
     */
    @KafkaListener(
            topics = "${app.administration.events-topic:administration.events}",
            groupId = "${app.administration.consumer-group:engine-challenge-administration}")
    public synchronized void onConfigurationChanged(String serializedEvent) {
        try {
            JsonNode envelope = objectMapper.readTree(serializedEvent);
            if (envelope == null || !envelope.isObject()) {
                return;
            }
            String eventId = envelope.path("event_id").asText(null);
            String eventType = envelope.path("event_type").asText();
            JsonNode eventVersion = envelope.path("event_version");
            if (!isSupportedEventType(eventType)
                    || !BACKOFFICE_PRODUCER.equals(envelope.path("producer").asText())
                    || !eventVersion.isIntegralNumber() || eventVersion.intValue() != 1
                    || eventId == null || eventId.isBlank() || processedEventIds.contains(eventId)) {
                return;
            }
            JsonNode payload = envelope.path("payload");
            UUID organizationId = organizationIdFrom(envelope);
            if (envelope.hasNonNull("organization_id") && organizationId == null) {
                LOGGER.warn("Invalid Backoffice parameter event organization was ignored eventId={}", eventId);
                return;
            }
            // Backoffice names the identifier param_key; key stays as the legacy name.
            String key = payload.hasNonNull("param_key")
                    ? payload.path("param_key").asText()
                    : payload.path("key").asText(null);
            if (key == null || key.isBlank()) {
                return;
            }
            updateDynamicCache(organizationId, eventType, key, payload);
            processedEventIds.add(eventId);
            if (processedEventIds.size() > MAX_TRACKED_EVENTS) {
                processedEventIds.remove(processedEventIds.iterator().next());
            }
        } catch (JsonProcessingException exception) {
            LOGGER.warn("Invalid Backoffice parameter event was ignored", exception);
        }
    }

    private static boolean isSupportedEventType(String eventType) {
        return EVENT_TYPE.equals(eventType) || DEFINITION_CREATED_EVENT_TYPE.equals(eventType);
    }

    private void updateDynamicCache(UUID organizationId, String eventType, String key, JsonNode payload) {
        if (parameterCache == null) {
            return;
        }
        JsonNode valueNode = resolveValueNode(eventType, payload);
        if (valueNode.isMissingNode() || valueNode.isNull()) {
            return;
        }
        JsonNode versionNode = payload.path("version");
        if (!versionNode.isIntegralNumber() || versionNode.intValue() < 1) {
            LOGGER.warn("DYNAMIC_PARAMETER_VERSION_MISSING eventType={} key={}", eventType, key);
            return;
        }
        parameterCache.update(organizationId, key, valueNode, versionNode.intValue());
    }

    private static UUID organizationIdFrom(JsonNode envelope) {
        JsonNode organizationNode = envelope.path("organization_id");
        if (organizationNode.isMissingNode() || organizationNode.isNull()) {
            return null;
        }
        if (!organizationNode.isTextual()) {
            return null;
        }
        try {
            UUID organizationId = UUID.fromString(organizationNode.textValue());
            return organizationId.toString().equals(organizationNode.textValue()) ? organizationId : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static JsonNode resolveValueNode(String eventType, JsonNode payload) {
        if (DEFINITION_CREATED_EVENT_TYPE.equals(eventType)) {
            return payload.path("default_value");
        }
        JsonNode valueNode = payload.path("value");
        if (!valueNode.isMissingNode() && !valueNode.isNull()) {
            return valueNode;
        }
        return payload.path("new_value");
    }
}
