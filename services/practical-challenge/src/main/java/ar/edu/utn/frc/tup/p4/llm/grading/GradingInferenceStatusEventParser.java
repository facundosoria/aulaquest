package ar.edu.utn.frc.tup.p4.llm.grading;

import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Validates an inference status event of the mixed llm.events topic.
 * Other event types, and inferences requested by another service, are
 * ignored; a broken owned event raises InvalidLlmEventException. The
 * event never carries the model output.
 */
@Component
public class GradingInferenceStatusEventParser {
    /** Common prefix of the three event types; the remote status completes it. */
    public static final String EVENT_PREFIX = "INFERENCE_";
    /** Terminal remote statuses the LLM service announces. */
    private static final Set<String> STATUSES = Set.of("COMPLETED", "FAILED", "CANCELLED");
    /** Version supported by the external contract. */
    private static final int EVENT_VERSION = 1;
    /** Canonical LLM producer. */
    private static final String PRODUCER = "tema-07-llm-service";
    /** Plain JSON parser. */
    private final ObjectMapper mapper;
    /** Identity this service uses when it requests an inference. */
    private final String callerService;

    /**
     * Creates the parser.
     * @param jsonMapper plain JSON parser
     * @param callerServiceId identity this service uses when it requests an inference
     */
    public GradingInferenceStatusEventParser(ObjectMapper jsonMapper,
            @Value("${app.engine.grading.inference.caller-service:practical-challenge-service}")
            String callerServiceId) {
        this.mapper = jsonMapper;
        this.callerService = callerServiceId;
    }

    /**
     * Parses an inference status event and ignores what this consumer does not own.
     * @param key Kafka aggregate key, the inference identity
     * @param body raw JSON envelope
     * @return the validated event, or empty for another event type or another caller
     */
    public Optional<GradingInferenceStatusEvent> parse(String key, String body) {
        JsonNode event = object(body);
        String type = LlmEventFields.requiredText(event, "event_type");
        if (!type.startsWith(EVENT_PREFIX) || !STATUSES.contains(type.substring(EVENT_PREFIX.length()))) {
            return Optional.empty();
        }
        JsonNode version = event.path("event_version");
        if (!version.isIntegralNumber() || version.asInt(-1) != EVENT_VERSION) {
            throw new InvalidLlmEventException("event_version must be 1");
        }
        if (!PRODUCER.equals(LlmEventFields.requiredText(event, "producer"))) {
            throw new InvalidLlmEventException("producer must be " + PRODUCER);
        }
        JsonNode payload = event.path("payload");
        if (!payload.isObject()) {
            throw new InvalidLlmEventException("payload must be an object");
        }
        if (!callerService.equals(LlmEventFields.requiredText(payload, "caller_service"))) {
            return Optional.empty();
        }
        UUID inferenceId = LlmEventFields.requiredUuid(payload, "inference_id");
        if (!inferenceId.toString().equals(key)) {
            throw new InvalidLlmEventException("Kafka key must match payload.inference_id");
        }
        String status = LlmEventFields.requiredText(payload, "status");
        if (!type.equals(EVENT_PREFIX + status)) {
            throw new InvalidLlmEventException("payload.status does not match the event type");
        }
        JsonNode reference = payload.path("external_reference");
        return Optional.of(new GradingInferenceStatusEvent(LlmEventFields.requiredUuid(event, "event_id"),
                inferenceId, status, reference.isTextual() ? reference.asText() : null));
    }

    private JsonNode object(String body) {
        try {
            JsonNode parsed = mapper.readTree(body);
            if (parsed == null || !parsed.isObject()) {
                throw new InvalidLlmEventException("event must be a JSON object");
            }
            return parsed;
        } catch (JsonProcessingException invalid) {
            throw new InvalidLlmEventException("event must contain valid JSON", invalid);
        }
    }
}
