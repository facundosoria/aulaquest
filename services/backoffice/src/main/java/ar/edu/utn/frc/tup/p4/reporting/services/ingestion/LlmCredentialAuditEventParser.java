package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditKeys;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.field;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.requireObject;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.text;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.uuid;

/** Parses T07 {@code PROVIDER_CREDENTIAL_*} events without I/O or secrets. */
@Component
@RequiredArgsConstructor
public final class LlmCredentialAuditEventParser {

    /** Supported provider credential audit actions from T07. */
    public static final Set<String> SUPPORTED = Set.of(
            AuditActions.PROVIDER_CREDENTIAL_CREATED,
            AuditActions.PROVIDER_CREDENTIAL_UPDATED,
            AuditActions.PROVIDER_CREDENTIAL_SECRET_ROTATED,
            AuditActions.PROVIDER_CREDENTIAL_DISABLED,
            AuditActions.PROVIDER_CREDENTIAL_FUNDS_TOPPED_UP,
            AuditActions.PROVIDER_CREDENTIAL_FUNDS_SET);

    /** Scopes of credentials owned by a person, kept out of the organization audit. */
    private static final Set<String> PERSONAL_SCOPES = Set.of("PERSONAL", "USER", "STUDENT");
    /** Only these scopes are projected; a missing or new scope is invalid. */
    private static final Set<String> ORGANIZATION_SCOPES = Set.of("GLOBAL", "COURSE");

    /** Shared JSON codec used to parse raw Kafka values. */
    private final ObjectMapper objectMapper;

    /** Reads a raw {@code llm.events} JSON envelope.
     * @param json raw Kafka record value
     * @return parsed facts, unsupported, or invalid reason */
    public LlmCredentialAuditParseResult parse(String json) {
        if (json == null || json.isBlank()) {
            return LlmCredentialAuditParseResult.unsupported();
        }
        try {
            return parse(objectMapper.readTree(json));
        } catch (JsonProcessingException exception) {
            return LlmCredentialAuditParseResult.unsupported();
        }
    }

    /** Reads an already parsed {@code llm.events} envelope tree.
     * @param envelope decoded JSON envelope
     * @return parsed facts, unsupported, or invalid reason */
    public LlmCredentialAuditParseResult parse(JsonNode envelope) {
        try {
            if (envelope == null || !envelope.isObject()) {
                return LlmCredentialAuditParseResult.unsupported();
            }
            String type = text(envelope, "event_type", false);
            if (type == null || !SUPPORTED.contains(type)) {
                return LlmCredentialAuditParseResult.unsupported();
            }
            JsonNode payload = envelope.get("payload");
            requireObject(payload, "payload");
            JsonNode entity = field(payload, "entity");
            requireObject(entity, "entity");
            String scope = text(entity, "scope", true).toUpperCase(Locale.ROOT);
            if (PERSONAL_SCOPES.contains(scope)) {
                return LlmCredentialAuditParseResult.unsupported();
            }
            if (!ORGANIZATION_SCOPES.contains(scope)) {
                throw new IllegalArgumentException("entity.scope is not supported");
            }
            return LlmCredentialAuditParseResult.parsed(readEvent(envelope, payload, entity, type, scope));
        } catch (IllegalArgumentException exception) {
            return LlmCredentialAuditParseResult.invalid(exception.getMessage());
        }
    }

    private LlmCredentialAuditEvent readEvent(JsonNode envelope, JsonNode payload, JsonNode entity,
                                              String type, String scope) {
        UUID credentialId = uuid(payload, "credential_id", true);
        String providerKey = text(entity, "provider_key", false);
        String displayName = text(entity, "display_name", false);
        UUID courseCohortId = uuid(entity, "course_cohort_id", false);
        String entityKey = AuditKeys.credential(credentialId);
        String entityLabel = StringUtils.hasText(displayName) ? displayName : entityKey;

        JsonNode actor = field(payload, "actor");
        requireObject(actor, "actor");
        AuditActorKind actorKind = resolveActorKind(text(actor, "kind", false));
        UUID userId = uuid(actor, "user_id", actorKind == AuditActorKind.PERSON);

        Map<String, Object> oldValue = new LinkedHashMap<>();
        Map<String, Object> newValue = new LinkedHashMap<>();
        Map<String, Object> metadata = LlmCredentialAuditSnapshots.metadata(
                credentialId, providerKey, displayName, scope, courseCohortId);
        String reason = LlmCredentialAuditSnapshots.populate(
                type, payload, credentialId, metadata, oldValue, newValue);

        return LlmCredentialAuditEvent.builder()
                .eventId(uuid(envelope, "event_id", true))
                .eventType(type)
                .organizationId(uuid(envelope, "organization_id", false))
                .occurredAt(occurredAt(envelope, payload))
                .credentialId(credentialId)
                .actorId(userId == null ? null : userId.toString())
                .actorKind(actorKind)
                .entityKey(entityKey)
                .entityLabel(entityLabel)
                .courseId(courseCohortId)
                .correlationId(CourseAuditEventParser.normalizeCorrelationId(text(envelope, "correlation_id", false)))
                .oldValue(oldValue.isEmpty() ? null : Collections.unmodifiableMap(oldValue))
                .newValue(newValue.isEmpty() ? null : Collections.unmodifiableMap(newValue))
                .reason(reason)
                .build();
    }

    private static AuditActorKind resolveActorKind(String kind) {
        if (!StringUtils.hasText(kind)) {
            return AuditActorKind.PERSON;
        }
        return switch (kind.toUpperCase(Locale.ROOT)) {
            case "PERSON" -> AuditActorKind.PERSON;
            case "SERVICE" -> AuditActorKind.SERVICE;
            case "SYSTEM" -> AuditActorKind.SYSTEM;
            default -> throw new IllegalArgumentException("actor.kind is invalid");
        };
    }

    private static Instant occurredAt(JsonNode envelope, JsonNode payload) {
        String raw = text(payload, "occurred_at", false);
        if (raw == null) {
            raw = text(envelope, "occurred_at", false);
        }
        if (raw == null) {
            throw new IllegalArgumentException("occurred_at is required");
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("occurred_at must be an ISO-8601 instant", exception);
        }
    }
}
