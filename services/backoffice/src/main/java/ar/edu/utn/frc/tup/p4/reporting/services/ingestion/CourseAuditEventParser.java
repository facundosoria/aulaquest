package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent.CourseAuditEventBuilder;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.requireObject;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.text;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.uuid;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.field;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Parses course governance facts without I/O, lookups or inferred history. */
@Component
@RequiredArgsConstructor
public final class CourseAuditEventParser {

    /** Supported governance actions; parameter changes are excluded. */
    private static final Set<String> SUPPORTED = Set.of(
            AuditActions.COURSE_COHORT_ACTIVATED, AuditActions.COURSE_COHORT_ARCHIVED,
            AuditActions.PROFESSOR_ASSIGNED, AuditActions.PROFESSOR_UNASSIGNED,
            AuditActions.COURSE_COHORT_AI_TOGGLED);

    /** Length of the cohort key's hexadecimal portion. */
    private static final int KEY_HEX_LENGTH = 8;

    /** Payload field naming the affected cohort. */
    private static final String COHORT_ID = "course_cohort_id";

    /** Explicit author takes precedence over event-specific author aliases. */
    private static final String ACTOR_ID = "actor_id";

    /** Professor identity field and diff key. */
    private static final String PROFESSOR_ID = "professor_id";

    /** AI setting field and diff key. */
    private static final String AI_ENABLED = "ai_enabled";

    /** State field used in activation and archive diffs. */
    private static final String STATUS = "status";

    /** Column width of administration.audit_entry.correlation_id. */
    private static final int MAX_CORRELATION_ID_LENGTH = 100;

    /** Injected JSON codec, shared with the existing ingestion pipeline. */
    private final ObjectMapper objectMapper;

    /**
     * Reads a complete envelope; unrelated types bypass payload validation.
     * @param json raw courses.events envelope
     * @return parsed facts, unsupported, or a safe rejection reason
     */
    public CourseAuditParseResult parse(String json) {
        if (json == null || json.isBlank()) {
            return CourseAuditParseResult.invalid("envelope is missing");
        }
        try {
            return parse(objectMapper.readTree(json));
        } catch (JsonProcessingException exception) {
            return CourseAuditParseResult.invalid("envelope is not valid JSON");
        }
    }

    /**
     * Reads an already decoded envelope without copying or modifying its tree.
     * @param envelope decoded courses.events envelope
     * @return parsed facts, unsupported, or a safe rejection reason
     */
    public CourseAuditParseResult parse(JsonNode envelope) {
        try {
            requireObject(envelope, "envelope");
            String type = text(envelope, "event_type", true);
            if (!SUPPORTED.contains(type)) {
                return CourseAuditParseResult.unsupported();
            }
            return CourseAuditParseResult.parsed(readEvent(envelope, type));
        } catch (IllegalArgumentException exception) {
            return CourseAuditParseResult.invalid(exception.getMessage());
        }
    }

    /**
     * Builds a stable code; the full cohort UUID remains a separate fact.
     * @param cohortId non-null cohort identity
     * @return short uppercase cohort code
     */
    public static String buildEntityKey(UUID cohortId) {
        Objects.requireNonNull(cohortId, "cohortId is required");
        return "COH-" + cohortId.toString().substring(0, KEY_HEX_LENGTH).toUpperCase(Locale.ROOT);
    }

    /**
     * Strips NUL characters and bounds correlation ids to column width.
     * @param correlationId raw correlation id, possibly null
     * @return bounded nonblank correlation id without NUL, or null
     */
    public static String normalizeCorrelationId(String correlationId) {
        if (correlationId == null) {
            return null;
        }
        String clean = correlationId.replace("\u0000", "").trim();
        if (clean.isEmpty()) {
            return null;
        }
        return clean.length() > MAX_CORRELATION_ID_LENGTH
                ? clean.substring(0, MAX_CORRELATION_ID_LENGTH) : clean;
    }

    /**
     * Normalizes the common envelope and the type-specific payload facts.
     * @param envelope supported envelope
     * @param type supported action
     * @return typed facts with only reported diffs
     */
    private CourseAuditEvent readEvent(JsonNode envelope, String type) {
        JsonNode payload = envelope.get("payload");
        requireObject(payload, "payload");
        UUID cohortId = uuid(payload, COHORT_ID, true);
        CourseAuditEventBuilder builder = CourseAuditEvent.builder()
                .eventId(uuid(envelope, "event_id", true)).eventType(type)
                .organizationId(uuid(envelope, "organization_id", true))
                .occurredAt(occurredAt(envelope, payload, type))
                .cohortId(cohortId).courseBaseId(uuid(payload, "course_base_id", false))
                .actorId(actor(payload, type))
                .correlationId(normalizeCorrelationId(text(envelope, "correlation_id", false)))
                .entityKey(buildEntityKey(cohortId));
        Map<String, Object> values = new LinkedHashMap<>();
        switch (type) {
            case AuditActions.COURSE_COHORT_ACTIVATED -> {
                values.put(STATUS, "ACTIVE");
                values.put("start_date", text(payload, "start_date", false));
                values.put("end_date", text(payload, "end_date", false));
            }
            case AuditActions.COURSE_COHORT_ARCHIVED -> values.put(STATUS, "ARCHIVED");
            case AuditActions.PROFESSOR_ASSIGNED, AuditActions.PROFESSOR_UNASSIGNED -> {
                String professorId = uuid(payload, PROFESSOR_ID, true).toString();
                builder.professorId(professorId);
                values.put(PROFESSOR_ID, professorId);
                if (AuditActions.PROFESSOR_ASSIGNED.equals(type)) {
                    String role = text(payload, "role", true);
                    builder.professorRole(role);
                    values.put("role", role);
                }
            }
            default -> {
                JsonNode enabled = field(payload, AI_ENABLED);
                if (enabled == null || !enabled.isBoolean()) {
                    throw new IllegalArgumentException(AI_ENABLED + " must be a boolean");
                }
                builder.aiEnabled(enabled.booleanValue());
                values.put(AI_ENABLED, enabled.booleanValue());
            }
        }
        Map<String, Object> snapshot = Collections.unmodifiableMap(values);
        if (AuditActions.PROFESSOR_UNASSIGNED.equals(type)) {
            builder.oldValue(snapshot);
        } else {
            builder.newValue(snapshot);
        }
        return builder.build();
    }

    /** Reads reported instants; clock fallback belongs to the projector.
     * @param envelope event metadata
     * @param payload event facts
     * @param type supported action
     * @return reported instant, or null when absent
     */
    private static Instant occurredAt(JsonNode envelope, JsonNode payload, String type) {
        String timestamp = text(envelope, "timestamp", false);
        String fieldName = "timestamp";
        if (timestamp == null) {
            fieldName = switch (type) {
                case AuditActions.COURSE_COHORT_ARCHIVED -> "archived_at";
                case AuditActions.PROFESSOR_ASSIGNED -> "assigned_at";
                case AuditActions.PROFESSOR_UNASSIGNED -> "unassigned_at";
                case AuditActions.COURSE_COHORT_AI_TOGGLED -> "changed_at";
                default -> "timestamp";
            };
            timestamp = text(payload, fieldName, false);
        }
        try {
            return timestamp == null ? null : Instant.parse(timestamp);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(fieldName + " must be an ISO-8601 instant", exception);
        }
    }

    /**
     * Reads the preferred author, then the event-specific author field.
     * @param payload reported facts
     * @param type supported action
     * @return canonical author UUID string, or null
     */
    private static String actor(JsonNode payload, String type) {
        UUID actorId = uuid(payload, ACTOR_ID, false);
        if (actorId == null) {
            if (AuditActions.PROFESSOR_ASSIGNED.equals(type)) {
                actorId = uuid(payload, "assigned_by_user_id", false);
            } else if (AuditActions.PROFESSOR_UNASSIGNED.equals(type)) {
                actorId = uuid(payload, "unassigned_by_user_id", false);
            }
        }
        return actorId == null ? null : actorId.toString();
    }

}
