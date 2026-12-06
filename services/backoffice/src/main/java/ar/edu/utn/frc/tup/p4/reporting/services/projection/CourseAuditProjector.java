package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSourceLookup;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSources;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Projects course facts within the consumer's read-write transaction. */
@Component
@RequiredArgsConstructor
public class CourseAuditProjector {

    /** Independent identity that lifecycle counters cannot suppress. */
    private static final String CONSUMER = "courses-audit-consumer";

    /** Source topic recorded by the shared processed-event mechanism. */
    private static final String TOPIC = "courses.events";

    /** Historical professor label added only to professor action snapshots. */
    private static final String PROFESSOR_NAME = "professor_name";

    /** Transactional deduplication store. */
    private final ProcessedEventRegistry registry;

    /** Durable replay protection even when processed-event history is lost. */
    private final AuditSourceLookup sourceLookup;

    /** Append-only audit boundary sharing the caller's transaction. */
    private final AuditRecorder recorder;

    /** Independent audit kill switch. */
    private final CourseAuditProperties properties;

    /** Projects without starting a transaction; failures escape for rollback.
     * @param event parsed course governance facts
     * @param eventId trusted event identity resolved by the consumer
     * @param organizationId trusted organization resolved by the consumer
     * @param names historical names resolved before the transaction
     * @return recorded, duplicate or disabled outcome */
    public CourseAuditProjectionOutcome project(CourseAuditEvent event, String eventId, UUID organizationId,
                                                 CourseAuditNames names) {
        if (!properties.isEnabled()) {
            return CourseAuditProjectionOutcome.DISABLED;
        }
        if (!registry.shouldProcess(organizationId, eventId, event.getEventType(), TOPIC, CONSUMER)) {
            return CourseAuditProjectionOutcome.DUPLICATE;
        }
        if (sourceLookup.existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, eventId)) {
            return CourseAuditProjectionOutcome.DUPLICATE;
        }
        CourseAuditNames safeNames = names == null ? CourseAuditNames.builder().build() : names;
        String courseName = stripNul(safeNames.getCourseName());
        boolean person = event.getActorId() != null;
        String actorName = person ? stripNul(safeNames.getActorName()) : null;
        String professorName = stripNul(safeNames.getProfessorName());
        String safeProfessorName = StringUtils.hasText(professorName) ? professorName : null;
        boolean professorEvent = AuditActions.PROFESSOR_ASSIGNED.equals(event.getEventType())
                || AuditActions.PROFESSOR_UNASSIGNED.equals(event.getEventType());
        recorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .occurredAt(event.getOccurredAt() == null ? Instant.now() : event.getOccurredAt())
                .eventType(event.getEventType()).entityType(AuditEntityTypes.COURSE_COHORT)
                .entityKey(event.getEntityKey())
                .entityLabel(StringUtils.hasText(courseName) ? courseName : event.getEntityKey())
                .courseId(event.getCohortId()).actorId(event.getActorId())
                .actorName(StringUtils.hasText(actorName) ? actorName : null)
                .actorKind(person ? AuditActorKind.PERSON : AuditActorKind.SYSTEM)
                .oldValue(snapshot(event.getOldValue(), professorEvent, safeProfessorName))
                .newValue(snapshot(event.getNewValue(), professorEvent, safeProfessorName))
                .correlationId(CourseAuditEventParser.normalizeCorrelationId(event.getCorrelationId()))
                .source(AuditSources.COURSE_SERVICE).sourceEventId(eventId).build());
        return CourseAuditProjectionOutcome.RECORDED;
    }

    /**
     * Checks without reserving ids whether audit projection may skip lookups.
     * @param organizationId trusted event organization
     * @param eventId unique event identity
     * @return true when projection is disabled or the event is already stored
     */
    @Transactional(readOnly = true)
    public boolean alreadyProjected(UUID organizationId, String eventId) {
        if (!properties.isEnabled()) {
            return true;
        }
        if (organizationId == null || !StringUtils.hasText(eventId)) {
            return false;
        }
        return registry.isProcessed(organizationId, eventId, CONSUMER)
                || sourceLookup.existsBySourceAndSourceEventId(AuditSources.COURSE_SERVICE, eventId);
    }

    private static String stripNul(String value) {
        return value == null ? null : value.replace("\u0000", "");
    }

    /** Copies professor snapshots without mutating the parser's facts.
     * @param values nullable reported snapshot
     * @param professorEvent whether this is a professor governance action
     * @param professorName nullable historical name
     * @return original snapshot or enriched copy; null means no reported facts */
    private Object snapshot(Map<String, Object> values, boolean professorEvent, String professorName) {
        if (values == null || !professorEvent) {
            return values;
        }
        Map<String, Object> enriched = new LinkedHashMap<>(values);
        enriched.put(PROFESSOR_NAME, professorName);
        return enriched;
    }
}
