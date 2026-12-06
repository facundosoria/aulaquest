package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredText;
import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredUtcInstant;
import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredUuid;

/** Validates the external event envelope and Kafka correlation metadata. */
@Component
@RequiredArgsConstructor
public class LlmScoreEventParser {
    /** Version supported by the external contract. */
    private static final int EVENT_VERSION = 1;
    /** Canonical evaluator producer. */
    private static final String PRODUCER = "tema-07-llm-service";
    /** Owned result events on the shared topic. */
    private static final Set<String> SUPPORTED = Set.of(LlmScoreProcessor.SCORE_CALCULATED,
            LlmScoreProcessor.SCORE_DEFERRED, LlmScoreProcessor.SCORE_NOT_EVALUATED,
            LlmScoreProcessor.SCORE_DEFERRED_RETRY_EXHAUSTED, LlmScoreProcessor.SCORE_UNDER_REVIEW);
    /** Optional envelope tenant field, after the payload since v13. */
    private static final String ORGANIZATION_FIELD = "organization_id";
    /** Required envelope fields; only organization_id may be added. */
    private static final Set<String> ENVELOPE_FIELDS = Set.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "payload");
    /** Accepted W3C trace syntax. */
    private static final Pattern TRACEPARENT = Pattern.compile(
            "00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
    /** Accepted platform request identifier syntax. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,200}");
    /** Plain JSON parser. */
    private final ObjectMapper mapper;

    /**
     * Parses owned events and ignores unrelated event types.
     * @param record raw event and required Kafka metadata
     * @return validated envelope, or empty for an unowned type
     */
    public Optional<LlmParsedScoreEvent> parse(LlmScoreRecord record) {
        JsonNode event = object(record.body());
        String type = requiredText(event, "event_type");
        if (!SUPPORTED.contains(type)) {
            return Optional.empty();
        }
        UUID organizationId = envelope(event, record, type);
        UUID eventId = requiredUuid(event, "event_id");
        Instant timestamp = requiredUtcInstant(event, "timestamp");
        JsonNode payload = event.path("payload");
        if (!payload.isObject()) {
            throw new InvalidLlmEventException("payload must be an object");
        }
        UUID attemptId = requiredUuid(payload, "attempt_id");
        if (!attemptId.toString().equals(record.key())) {
            throw new InvalidLlmEventException("Kafka key must match payload.attempt_id");
        }
        return Optional.of(new LlmParsedScoreEvent(type, eventId, timestamp, attemptId,
                requiredUuid(payload, "course_cohort_id"), requiredUuid(payload, "learner_id"), payload,
                organizationId));
    }

    private UUID envelope(JsonNode event, LlmScoreRecord record, String type) {
        Set<String> fields = new HashSet<>();
        event.fieldNames().forEachRemaining(fields::add);
        boolean hasOrganization = fields.remove(ORGANIZATION_FIELD);
        if (!fields.equals(ENVELOPE_FIELDS)) {
            throw new InvalidLlmEventException(
                    "event envelope must contain exactly the six contract fields, optionally with organization_id");
        }
        JsonNode version = event.path("event_version");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt(-1) != EVENT_VERSION) {
            throw new InvalidLlmEventException("event_version must be 1");
        }
        if (!PRODUCER.equals(requiredText(event, "producer"))) {
            throw new InvalidLlmEventException("producer must be " + PRODUCER);
        }
        if (!requiredUuid(event, "event_id").toString().equals(record.eventId())) {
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
        return organization(event, record, hasOrganization);
    }

    // Organization is optional: older events may carry only the header, or neither.
    private UUID organization(JsonNode event, LlmScoreRecord record, boolean inBody) {
        UUID fromBody = inBody ? requiredUuid(event, ORGANIZATION_FIELD) : null;
        if (record.organizationId() == null) {
            return fromBody;
        }
        UUID fromHeader;
        try {
            fromHeader = UUID.fromString(record.organizationId());
        } catch (IllegalArgumentException invalid) {
            throw new InvalidLlmEventException("organization_id header must match the envelope", invalid);
        }
        if (fromBody != null && !fromBody.equals(fromHeader)) {
            throw new InvalidLlmEventException("organization_id header must match the envelope");
        }
        return fromHeader;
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
