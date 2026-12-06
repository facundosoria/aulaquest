package ar.edu.utn.frc.tup.p4.administration.audit;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Independent phase-two read fixtures; reasons remain null by default. */
final class OwnActionFixtures {
    /** Organization visible through the trusted request. */
    static final UUID ORGANIZATION = new UUID(0L, 1L);
    /** Organization which must never leak into reads or exports. */
    static final UUID OTHER_ORGANIZATION = new UUID(0L, 2L);
    /** Course attached to a subset of every event type. */
    static final UUID COURSE = new UUID(0L, 3L);
    /** Inclusive lower timestamp boundary. */
    static final Instant BASE = Instant.parse("2026-10-01T12:00:00Z");
    /** Repeated primary values deliberately cross page boundaries. */
    static final int COPIES = 3;
    /** Small page size deliberately splits ties. */
    static final int PAGE_SIZE = 2;
    /** All fourteen phase-two actions, entity types and readable keys. */
    static final List<List<String>> TYPES = List.of(
            List.of("LLM_MODEL_CREATED", "LLM_MODEL", "openai/model@v1"),
            List.of("LLM_MODEL_ACTIVATED", "LLM_MODEL", "openai/model@v1"),
            List.of("LLM_MODEL_DELETED", "LLM_MODEL", "openai/model@v1"),
            List.of("LLM_CREDENTIAL_CREATED", "LLM_CREDENTIAL", "openai/Evaluation"),
            List.of("LLM_CREDENTIAL_DELETED", "LLM_CREDENTIAL", "openai/Evaluation"),
            List.of("ALERT_THRESHOLD_CREATED", "ALERT_THRESHOLD", "FAILURE_RATE"),
            List.of("ALERT_THRESHOLD_UPDATED", "ALERT_THRESHOLD", "FAILURE_RATE"),
            List.of("ALERT_THRESHOLD_DELETED", "ALERT_THRESHOLD", "FAILURE_RATE"),
            List.of("REPORT_EXPORTED", "REPORT_EXPORT", "CSAT"),
            List.of("GIT_INTEGRATION_CHANGED", "GIT_INTEGRATION", "Git integration"),
            List.of("ALERT_RESOLVED", "ALERT", "FAILURE_RATE@course"),
            List.of("ALERT_DELETED", "ALERT", "FAILURE_RATE@course"),
            List.of("MANUAL_ALERT_CREATED", "MANUAL_ALERT", "Review progress"),
            List.of("MANUAL_ALERT_DELETED", "MANUAL_ALERT", "Review progress"));

    /** Prevents construction of this fixture catalogue. */
    private OwnActionFixtures() {
    }

    /** Builds an input with repeated primary sort values.
     * @param type event, entity and readable key
     * @param copy fixture variant
     * @return safe recorder input
     */
    static AuditRecord record(List<String> type, int copy) {
        return AuditRecord.builder().organizationId(ORGANIZATION).eventType(type.getFirst())
                .entityType(type.get(1)).entityKey(type.get(2))
                .entityLabel(copy == 0 ? "Alpha historical label" : "Zulu historical label")
                .occurredAt(BASE.plusSeconds(copy == 0 ? 0 : 1))
                .actorId(copy == 0 ? "other-admin" : "test-user")
                .actorName(copy == 0 ? "Zoe Admin" : "ana Admin")
                .actorRole("ADMIN").actorKind(AuditActorKind.PERSON)
                .courseId(copy == 0 ? null : COURSE).newValue(Map.of("enabled", true)).build();
    }

    /** Computes order independently of production specifications.
     * @param field public column
     * @param direction primary direction
     * @return documented primary and tie-break order
     */
    static Comparator<AuditEntry> order(String field, String direction) {
        Comparator<AuditEntry> primary = switch (field) {
            case "occurred_at" -> Comparator.comparing(AuditEntry::getOccurredAt);
            case "entity_key" -> Comparator.comparing(AuditEntry::getEntityKey);
            case "entity_name" -> Comparator.comparing(entry -> entry.getEntityLabel().toLowerCase(Locale.ROOT));
            case "actor_name" -> Comparator.comparing(entry -> entry.getActorName().toLowerCase(Locale.ROOT));
            case "event_type" -> Comparator.comparing(AuditEntry::getEventType);
            case "entity_type" -> Comparator.comparing(AuditEntry::getEntityType);
            default -> throw new IllegalArgumentException("Unknown fixture sort: " + field);
        };
        if ("desc".equals(direction)) {
            primary = primary.reversed();
        }
        if (!"occurred_at".equals(field)) {
            primary = primary.thenComparing(AuditEntry::getOccurredAt, Comparator.reverseOrder());
        }
        // PostgreSQL compares UUIDs unsigned, unlike UUID.compareTo.
        return primary.thenComparing(entry -> entry.getId().toString(), Comparator.reverseOrder());
    }
}
