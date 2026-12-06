package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.events.EventParser;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;

/** Consumes SYSTEM values independently of the PAR invalidation group. */
@RequiredArgsConstructor
public class DynamicParameterListener {

    /** Publisher identity agreed in the administration event contract. */
    private static final String BACKOFFICE_PRODUCER = "tema-12-backoffice-service";

    /** Factory defaults and owned keys. */
    private final ParameterCatalog catalog;
    /** Revision-aware in-memory values. */
    private final DynamicParameterCache cache;

    /** Validates the existing envelope and routes only supported events.
     * @param json plain UTF-8 event
     * @param acknowledgment manual offset acknowledgment
     */
    @KafkaListener(topics = "${app.kafka.topics.backoffice}",
            groupId = "${app.parameters.consumer-group:tema-10-roadmap-service-parameter-catalog}"
                    + "-${app.parameters.instance-id:${random.uuid}}",
            properties = "auto.offset.reset=earliest")
    public void onMessage(String json, Acknowledgment acknowledgment) {
        EventParser.ParsedEnvelope event = EventParser.parse(json);
        boolean created = "PARAMETER_DEFINITION_CREATED".equals(event.eventType());
        if (BACKOFFICE_PRODUCER.equals(event.producer())
                && (created || "GLOBAL_CONFIGURATION_CHANGED".equals(event.eventType()))) {
            apply(event.organizationId(), event.payload(), created);
        }
        acknowledgment.acknowledge();
    }

    /** Applies owned SYSTEM values, using the existing DLT for malformed metadata.
     * @param organizationId organization of the envelope; null for a platform default
     * @param payload event payload
     * @param created whether the value is carried in default_value
     */
    private void apply(UUID organizationId, JsonNode payload, boolean created) {
        JsonNode key = payload.path("param_key");
        if (!key.isTextual() || key.asText().isBlank()) {
            throw new NonRetryableEventException("Dynamic parameter payload requires param_key");
        }
        if (catalog.declaration(key.asText()).isEmpty()) {
            return;
        }
        if (!created && organizationId == null) {
            // Solo el default de plataforma viaja sin organización.
            throw new NonRetryableEventException("Dynamic parameter override requires organization_id");
        }
        JsonNode version = payload.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() <= 0
                || !"SYSTEM".equals(payload.path("parameter_type").asText())) {
            throw new NonRetryableEventException("Invalid dynamic parameter scope or version");
        }
        boolean active = !payload.has("status") || "ACTIVE".equals(payload.path("status").asText());
        cache.apply(organizationId, key.asText(), payload.path(created ? "default_value" : "value"),
                version.longValue(), active);
    }
}
