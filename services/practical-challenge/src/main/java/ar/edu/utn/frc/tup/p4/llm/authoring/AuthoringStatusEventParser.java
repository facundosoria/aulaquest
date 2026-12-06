package ar.edu.utn.frc.tup.p4.llm.authoring;

import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates an authoring status event of the mixed llm.events topic.
 * Other types are ignored; a broken owned event raises InvalidLlmEventException.
 */
@Component
@RequiredArgsConstructor
public class AuthoringStatusEventParser {
    /** Event announcing a ready ChangeSet. */
    public static final String READY_EVENT = "AUTHORING_CHANGESET_READY";
    /** Event announcing a request that ended without ChangeSet. */
    public static final String FAILED_EVENT = "AUTHORING_CHANGESET_FAILED";
    /** Remote status of a ready request. */
    public static final String READY = "READY";
    /** Remote status of a failed request. */
    public static final String FAILED = "FAILED";
    /** Version supported by the external contract. */
    private static final int EVENT_VERSION = 1;
    /** Canonical LLM producer. */
    private static final String PRODUCER = "tema-07-llm-service";
    /** Envelope fields that must always be present. */
    private static final Set<String> REQUIRED_FIELDS = Set.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "payload");
    /** Tenant field of the envelope, mandatory on these events. */
    private static final String ORGANIZATION_FIELD = "organization_id";
    /** Accepted W3C trace syntax. */
    private static final Pattern TRACEPARENT = Pattern.compile(
            "00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
    /** Accepted platform request identifier syntax. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,200}");
    /** Safe failure code syntax. */
    private static final Pattern FAILURE_CODE = Pattern.compile("[A-Za-z0-9_]{1,64}");
    /** Plain JSON parser. */
    private final ObjectMapper mapper;

    /**
     * Parses an authoring status event and ignores unrelated event types.
     * @param record raw event and required Kafka metadata
     * @return the validated event, or empty for a type this consumer does not own
     */
    public Optional<AuthoringStatusEvent> parse(AuthoringStatusRecord record) {
        JsonNode event = object(record.body());
        String type = LlmEventFields.requiredText(event, "event_type");
        if (!READY_EVENT.equals(type) && !FAILED_EVENT.equals(type)) {
            return Optional.empty();
        }
        UUID organizationId = envelope(event, record, type);
        JsonNode payload = event.path("payload");
        if (!payload.isObject()) {
            throw new InvalidLlmEventException("payload must be an object");
        }
        UUID requestId = LlmEventFields.requiredUuid(payload, "request_id");
        if (!requestId.toString().equals(record.key())) {
            throw new InvalidLlmEventException("Kafka key must match payload.request_id");
        }
        boolean ready = READY_EVENT.equals(type);
        if (!(ready ? READY : FAILED).equals(LlmEventFields.requiredText(payload, "status"))) {
            throw new InvalidLlmEventException("payload.status does not match the event type");
        }
        String failureCode = ready ? null : LlmEventFields.requiredText(payload, "failure_code");
        if (failureCode != null && !FAILURE_CODE.matcher(failureCode).matches()) {
            throw new InvalidLlmEventException("payload.failure_code is not a safe code");
        }
        return Optional.of(new AuthoringStatusEvent(LlmEventFields.requiredUuid(event, "event_id"),
                organizationId, requestId, LlmEventFields.requiredUuid(payload, "course_cohort_id"),
                LlmEventFields.requiredUuid(payload, "challenge_id"), ready ? READY : FAILED, failureCode));
    }

    private UUID envelope(JsonNode event, AuthoringStatusRecord record, String type) {
        Set<String> fields = new HashSet<>();
        event.fieldNames().forEachRemaining(fields::add);
        boolean hasOrganization = fields.remove(ORGANIZATION_FIELD);
        if (!hasOrganization || !fields.equals(REQUIRED_FIELDS)) {
            throw new InvalidLlmEventException(
                    "event envelope must contain the six contract fields and organization_id");
        }
        JsonNode version = event.path("event_version");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt(-1) != EVENT_VERSION) {
            throw new InvalidLlmEventException("event_version must be 1");
        }
        if (!PRODUCER.equals(LlmEventFields.requiredText(event, "producer"))) {
            throw new InvalidLlmEventException("producer must be " + PRODUCER);
        }
        LlmEventFields.requiredUtcInstant(event, "timestamp");
        if (!LlmEventFields.requiredUuid(event, "event_id").toString().equals(record.eventId())) {
            throw new InvalidLlmEventException("eventId header must match the envelope");
        }
        if (!type.equals(record.eventType())) {
            throw new InvalidLlmEventException("eventType header must match the envelope");
        }
        if (record.traceparent() == null || !TRACEPARENT.matcher(record.traceparent()).matches()) {
            throw new InvalidLlmEventException("traceparent header is invalid");
        }
        if (record.requestId() == null || !REQUEST_ID.matcher(record.requestId()).matches()) {
            throw new InvalidLlmEventException("X-Request-Id header is invalid");
        }
        UUID organizationId = LlmEventFields.requiredUuid(event, ORGANIZATION_FIELD);
        if (!organizationId.toString().equals(record.organizationId())) {
            throw new InvalidLlmEventException("organization_id header must match the envelope");
        }
        return organizationId;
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
