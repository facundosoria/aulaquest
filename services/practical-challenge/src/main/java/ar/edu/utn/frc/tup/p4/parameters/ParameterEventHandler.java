package ar.edu.utn.frc.tup.p4.parameters;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Applies the events of the administration topic to the {@link ParameterCache}. It is a tolerant reader: it
 * keeps only {@code PARAMETER_DEFINITION_CREATED} and {@code GLOBAL_CONFIGURATION_CHANGED}, and within them only
 * the {@code t05.*} keys; every other event or key is ignored without failing.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class ParameterEventHandler {

    /** Event types that carry a value for a parameter. */
    private static final Set<String> HANDLED_TYPES =
            Set.of("PARAMETER_DEFINITION_CREATED", "GLOBAL_CONFIGURATION_CHANGED");

    /** Parses the plain JSON text of the record. */
    private final ObjectMapper mapper = new ObjectMapper();

    /** Where the values of the keys this service reads are kept. */
    private final ParameterCache cache;

    /**
     * Creates the handler.
     * @param parameterCache cache updated by the handled events
     */
    public ParameterEventHandler(ParameterCache parameterCache) {
        this.cache = parameterCache;
    }

    /**
     * Handles one record value.
     * @param json the plain JSON envelope as received
     * @throws InvalidParameterEventException when the text is not JSON
     */
    public void handle(String json) {
        JsonNode envelope;
        try {
            envelope = mapper.readTree(json);
        } catch (JsonProcessingException | IllegalArgumentException malformed) {
            throw new InvalidParameterEventException("The administration event is not valid JSON", malformed);
        }
        if (envelope == null || !HANDLED_TYPES.contains(envelope.path("event_type").asText(""))) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        String key = payload.path("param_key").asText("");
        if (!key.startsWith(ParameterCatalog.KEY_PREFIX)) {
            return;
        }
        UUID organizationId = organizationId(envelope);
        if ("GLOBAL_CONFIGURATION_CHANGED".equals(envelope.path("event_type").asText())
                && organizationId == null) {
            cache.invalidatePlatformDefault(key);
            return;
        }
        JsonNode value = payload.has("value") ? payload.get("value") : payload.path("default_value");
        if (value.isMissingNode() || value.isNull()) {
            log.warn("Ignoring the event of {}: it carries no value", key);
            return;
        }
        if (organizationId == null) {
            cache.updatePlatformDefault(key, value, payload.path("version").asInt(0));
        } else {
            cache.update(organizationId, key, value, payload.path("version").asInt(0));
        }
    }

    private static UUID organizationId(JsonNode envelope) {
        JsonNode organization = envelope.get("organization_id");
        if (organization == null || organization.isNull()) {
            return null;
        }
        try {
            return UUID.fromString(organization.asText());
        } catch (IllegalArgumentException malformed) {
            throw new InvalidParameterEventException("The administration event organization_id is not a UUID",
                    malformed);
        }
    }
}
