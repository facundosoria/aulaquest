package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSourceLookup;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSources;
import ar.edu.utn.frc.tup.p4.reporting.configs.LlmCredentialAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.UUID;

/** Projects T07 credential audit events into {@code audit_entry}. */
@Component
@RequiredArgsConstructor
public class LlmCredentialAuditProjector {

    /** Independent consumer identity in {@code processed_event}. */
    public static final String CONSUMER = "llm-credential-audit-consumer";

    /** Source topic recorded by the shared processed-event mechanism. */
    static final String TOPIC = "llm.events";

    /** Transactional deduplication store. */
    private final ProcessedEventRegistry registry;

    /** Durable replay protection against {@code administration.audit_entry}. */
    private final AuditSourceLookup sourceLookup;

    /** Append-only audit boundary sharing the caller's transaction. */
    private final AuditRecorder recorder;

    /** Independent kill switch for T07 credential audit projection. */
    private final LlmCredentialAuditProperties properties;

    /** Projects a parsed credential event within an active transaction.
     * @param event parsed credential audit facts
     * @param eventId trusted event identifier
     * @param organizationId trusted organization identifier
     * @param actorName resolved historical actor name, or null
     * @return recorded, duplicate, or disabled outcome */
    public CourseAuditProjectionOutcome project(LlmCredentialAuditEvent event, String eventId,
                                                UUID organizationId, String actorName) {
        if (!properties.isEnabled()) {
            return CourseAuditProjectionOutcome.DISABLED;
        }
        if (!registry.shouldProcess(organizationId, eventId, event.getEventType(), TOPIC, CONSUMER)) {
            return CourseAuditProjectionOutcome.DUPLICATE;
        }
        if (sourceLookup.existsBySourceAndSourceEventId(AuditSources.LLM_SERVICE, eventId)) {
            return CourseAuditProjectionOutcome.DUPLICATE;
        }
        String safeActorName = event.getActorKind() == AuditActorKind.PERSON ? stripNul(actorName) : null;
        recorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .occurredAt(event.getOccurredAt() == null ? Instant.now() : event.getOccurredAt())
                .eventType(event.getEventType())
                .entityType(AuditEntityTypes.LLM_CREDENTIAL)
                .entityKey(event.getEntityKey())
                .entityLabel(event.getEntityLabel())
                .actorId(event.getActorId())
                .actorName(StringUtils.hasText(safeActorName) ? safeActorName : null)
                .actorKind(event.getActorKind())
                .oldValue(event.getOldValue())
                .newValue(event.getNewValue())
                .reason(stripNul(event.getReason()))
                .courseId(event.getCourseId())
                .correlationId(CourseAuditEventParser.normalizeCorrelationId(event.getCorrelationId()))
                .source(AuditSources.LLM_SERVICE)
                .sourceEventId(eventId)
                .build());
        return CourseAuditProjectionOutcome.RECORDED;
    }

    /** Checks without reserving ids whether lookups may be skipped.
     * @param organizationId trusted event organization
     * @param eventId unique event identifier
     * @return true when disabled or already stored */
    @Transactional(readOnly = true)
    public boolean alreadyProjected(UUID organizationId, String eventId) {
        if (!properties.isEnabled()) {
            return true;
        }
        if (organizationId == null || !StringUtils.hasText(eventId)) {
            return false;
        }
        return registry.isProcessed(organizationId, eventId, CONSUMER)
                || sourceLookup.existsBySourceAndSourceEventId(AuditSources.LLM_SERVICE, eventId);
    }

    private static String stripNul(String value) {
        return value == null ? null : value.replace("\u0000", "");
    }
}
