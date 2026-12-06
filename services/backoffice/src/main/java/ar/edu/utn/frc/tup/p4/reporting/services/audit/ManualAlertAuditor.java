package ar.edu.utn.frc.tup.p4.reporting.services.audit;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCourseIds;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditKeys;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Records successful manual alert actions inside their local transaction. */
@Component
@RequiredArgsConstructor
public class ManualAlertAuditor {

    /** Shared append-only writer joining the business transaction. */
    private final AuditRecorder recorder;

    /** Shared trusted actor identity policy. */
    private final AuditActorResolver actorResolver;

    /** Trusted request and trace correlation. */
    private final AuditCorrelationResolver correlationResolver;

    /** Records creation after every notice has been queued.
     * @param alert newly persisted manual alert
     */
    public void created(final ManualAlert alert) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", alert.getId().toString());
        after.put("title", alert.getTitle());
        after.put("recipients", alert.getRecipients().name());
        after.put("notices_count", alert.getNoticesCount());
        after.put("course_id", alert.getCourseId());
        record(alert, AuditActions.MANUAL_ALERT_CREATED, null, after);
    }

    /** Records logical deletion without retaining the private message.
     * @param alert metadata loaded before deletion
     */
    public void deleted(final ManualAlert alert) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("id", alert.getId().toString());
        before.put("title", alert.getTitle());
        before.put("course_id", alert.getCourseId());
        record(alert, AuditActions.MANUAL_ALERT_DELETED, before, Map.of("deleted", true));
    }

    /** Builds the common entity, tenant and actor routing fields.
     * @param alert source of readable alert identity
     * @param action successful administrative action
     * @param before plain prior snapshot
     * @param after plain resulting snapshot
     */
    private void record(final ManualAlert alert, final String action,
                        final Map<String, Object> before, final Map<String, Object> after) {
        AuditActor actor = actorResolver.current();
        recorder.record(AuditRecord.builder()
                .organizationId(OrganizationContext.requireOrganizationId())
                .eventType(action)
                .entityType(AuditEntityTypes.MANUAL_ALERT)
                .entityKey(AuditKeys.manualAlert(alert.getId()))
                .entityLabel(alert.getTitle())
                .courseId(AuditCourseIds.parseOrNull(alert.getCourseId()))
                .actorId(actor.getActorId())
                .actorRole(actor.getActorRole())
                .actorKind(actor.getActorKind())
                .correlationId(correlationResolver.current())
                .oldValue(before)
                .newValue(after)
                .build());
    }
}
