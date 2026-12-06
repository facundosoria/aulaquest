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
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Records successful manual alert actions inside their local transaction. */
@Component
@RequiredArgsConstructor
public class AlertAuditor {

    /** Shared append-only writer joining the business transaction. */
    private final AuditRecorder recorder;

    /** Shared trusted actor identity policy. */
    private final AuditActorResolver actorResolver;

    /** Trusted request and trace correlation. */
    private final AuditCorrelationResolver correlationResolver;

    /** Records a completed manual resolution without mutable entity snapshots.
     * @param alert persisted resolved alert
     * @param statusBefore lifecycle status captured before resolution
     */
    public void resolved(final Alert alert, final AlertStatus statusBefore) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("alert_id", alert.getId().toString());
        before.put("status", statusBefore.name());
        before.put("current_value", alert.getCurrentValue());
        record(alert, AuditActions.ALERT_RESOLVED, before,
                Map.of("status", AlertStatus.RESOLVED.name()));
    }

    /** Records a successful logical deletion using its pre-read metadata.
     * @param alert alert as loaded before the logical deletion
     */
    public void deleted(final Alert alert) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("alert_id", alert.getId().toString());
        before.put("status", alert.getStatus().name());
        before.put("indicator", alert.getIndicator().name());
        before.put("course_id", alert.getCourseId());
        record(alert, AuditActions.ALERT_DELETED, before, Map.of("deleted", true));
    }

    /** Builds the common entity, tenant and actor routing fields.
     * @param alert source of readable alert identity
     * @param action successful administrative action
     * @param before plain prior snapshot
     * @param after plain resulting snapshot
     */
    private void record(final Alert alert, final String action,
                        final Map<String, Object> before, final Map<String, Object> after) {
        AuditActor actor = actorResolver.current();
        recorder.record(AuditRecord.builder()
                .organizationId(OrganizationContext.requireOrganizationId())
                .eventType(action)
                .entityType(AuditEntityTypes.ALERT)
                .entityKey(AuditKeys.alert(alert.getId()))
                .entityLabel(alert.getIndicator().name())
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
